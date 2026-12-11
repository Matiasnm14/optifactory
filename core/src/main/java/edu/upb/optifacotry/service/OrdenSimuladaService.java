package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.EnviarOrdenSimuladaRequestDto;
import edu.upb.optifacotry.repository.dto.request.PrepararOrdenSimuladaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EnvioOrdenSimuladaResponseDto;
import edu.upb.optifacotry.repository.dto.response.EnvioOrdenSimuladaResponseDto.Estado;
import edu.upb.optifacotry.repository.dto.response.MaquinaSimuladaResponseDto;
import edu.upb.optifacotry.repository.entity.EnvioOrden;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.repos.EnvioOrdenRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
public class OrdenSimuladaService {
    private final EnvioOrdenRepository envios;
    private final OrdenProduccionRepository ordenes;
    private final MaquinaRepository maquinas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JsonMapper json;
    private final long esperaSegundos;

    public OrdenSimuladaService(EnvioOrdenRepository envios, OrdenProduccionRepository ordenes,
            MaquinaRepository maquinas, PermisosService permisos, EntidadesJpa entidades, JsonMapper json,
            @Value("${optifactory.integracion.ordenes.espera-segundos:30}") long esperaSegundos) {
        this.envios = envios;
        this.ordenes = ordenes;
        this.maquinas = maquinas;
        this.permisos = permisos;
        this.entidades = entidades;
        this.json = json;
        if (esperaSegundos < 1) {
            throw new IllegalArgumentException("La espera de órdenes simuladas debe ser positiva.");
        }
        this.esperaSegundos = esperaSegundos;
    }

    @Transactional(readOnly = true)
    public List<MaquinaSimuladaResponseDto> maquinasDisponibles() {
        return maquinas.findAll(MaquinaRepository.simuladasActivas(permisos.actorActual().areas())).stream()
                .map(maquina -> new MaquinaSimuladaResponseDto(maquina.getId(), maquina.getCodigo(),
                        maquina.getNombre(), maquina.getFuente().getId(), maquina.getIdentificadorExterno()))
                .toList();
    }

    @Transactional
    public EnvioOrdenSimuladaResponseDto preparar(PrepararOrdenSimuladaRequestDto datos) {
        var orden = ordenes.findById(datos.ordenId())
                .orElseThrow(() -> new ResourceNotFoundException(datos.ordenId()));
        var maquina = buscarMaquina(datos.maquinaId());
        verificarAreas(orden, maquina);
        validarDestino(orden, maquina);

        var version = orden.getVersion();
        if (version == null || version.getProducto() == null || orden.getCodigo() == null
                || orden.getCodigo().isBlank() || orden.getCantidadObjetivo() == null
                || orden.getCantidadObjetivo().signum() <= 0 || orden.getFechaObjetivo() == null) {
            throw new ConflictException("La orden requiere código, producto, versión, cantidad positiva y fecha objetivo.");
        }

        var envio = new EnvioOrden();
        envio.setOrden(orden);
        envio.setMaquina(maquina);
        envio.setFuente(maquina.getFuente());
        envio.setCorrelacion(UUID.randomUUID().toString());
        envio.setEstado(Estado.PENDIENTE_DE_ENVIO.name());
        envio.setCreadoEn(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        envio.setContenido(json.valueToTree(new ContenidoOrden(envio.getCorrelacion(), orden.getId(),
                orden.getCodigo(), version.getProducto().getId(), version.getId(), orden.getCantidadObjetivo(),
                orden.getFechaObjetivo(), maquina.getFuente().getId(), maquina.getId(),
                maquina.getIdentificadorExterno())));
        return respuesta(envios.save(envio), envio.getCreadoEn());
    }

    @Transactional
    public EnvioOrdenSimuladaResponseDto enviar(UUID id, EnviarOrdenSimuladaRequestDto datos) {
        var envio = verificarEnvioSimulado(entidades.bloquear(EnvioOrden.class, id));
        var ahora = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        if (!Estado.PENDIENTE_DE_ENVIO.name().equals(envio.getEstado())) {
            return respuesta(envio, ahora);
        }

        var maquina = envio.getMaquina();
        validarDestino(envio.getOrden(), maquina);
        if (!envio.getFuente().getId().equals(maquina.getFuente().getId())
                || !maquina.getIdentificadorExterno().equals(envio.getContenido().get("identificadorExterno").asText())) {
            throw new ConflictException("El destino de la orden cambió. Prepara un nuevo envío.");
        }
        String motivo = datos.motivo() == null || datos.motivo().isBlank() ? null : datos.motivo().strip();
        if (motivo != null && datos.escenario() != EnviarOrdenSimuladaRequestDto.Escenario.RECHAZO) {
            throw new InvalidRequestException("El motivo se admite para el escenario de rechazo.");
        }

        envio.setEstado(Estado.ENVIADA.name());
        envio.setEnviadoEn(ahora);
        envio.setVenceEn(ahora.plusSeconds(esperaSegundos));

        var estadoRespuesta = switch (datos.escenario()) {
            case RECEPCION -> Estado.RECIBIDA;
            case RECHAZO -> Estado.RECHAZADA;
            case SIN_RESPUESTA -> null;
        };
        if (estadoRespuesta != null) {
            envio.setRespuesta(json.valueToTree(new Confirmacion(envio.getCorrelacion(), estadoRespuesta, motivo)));
            envio.setEstado(estadoRespuesta.name());
            envio.setMotivo(motivo);
            envio.setRespondidoEn(ahora);
        }
        return respuesta(envio, ahora);
    }

    @Transactional(readOnly = true)
    public EnvioOrdenSimuladaResponseDto consultar(UUID id) {
        var envio = verificarEnvioSimulado(envios.findById(id).orElseThrow(() -> new ResourceNotFoundException(id)));
        return respuesta(envio, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<EnvioOrdenSimuladaResponseDto> historial(UUID maquinaId) {
        verificarAreaMaquina(buscarMaquina(maquinaId));
        var ahora = Instant.now();
        return envios.findTop100ByMaquina_IdAndOrden_Area_IdInOrderByCreadoEnDescIdDesc(
                        maquinaId, permisos.actorActual().areas()).stream()
                .map(envio -> respuesta(envio, ahora)).toList();
    }

    private Maquina buscarMaquina(UUID id) {
        return maquinas.findById(id).orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private EnvioOrden verificarEnvioSimulado(EnvioOrden envio) {
        if (envio.getMaquina() == null) {
            throw new ResourceNotFoundException(envio.getId());
        }
        verificarAreas(envio.getOrden(), envio.getMaquina());
        return envio;
    }

    private void verificarAreas(OrdenProduccion orden, Maquina maquina) {
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> AmbitoAreas.presentes(entidades.id(orden.getArea())));
        verificarAreaMaquina(maquina);
    }

    private void verificarAreaMaquina(Maquina maquina) {
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> AmbitoAreas.presentes(
                maquina.getLinea() == null ? null : entidades.id(maquina.getLinea().getArea())));
    }

    private void validarDestino(OrdenProduccion orden, Maquina maquina) {
        if (!Boolean.TRUE.equals(maquina.getActivo()) || maquina.getFuente() == null
                || !"SIMULADA".equalsIgnoreCase(maquina.getFuente().getTipo())
                || maquina.getIdentificadorExterno() == null || maquina.getIdentificadorExterno().isBlank()) {
            throw new ConflictException("El destino requiere una máquina activa con identificador y fuente simulada.");
        }
        var linea = maquina.getLinea();
        if (!entidades.id(orden.getArea()).equals(entidades.id(linea.getArea()))
                || (orden.getLinea() != null && !entidades.id(orden.getLinea()).equals(linea.getId()))) {
            throw new ConflictException("La máquina debe pertenecer al área y a la línea asignada a la orden.");
        }
    }

    private EnvioOrdenSimuladaResponseDto respuesta(EnvioOrden envio, Instant ahora) {
        var estado = Estado.valueOf(envio.getEstado());
        if (estado == Estado.ENVIADA && !ahora.isBefore(envio.getVenceEn())) {
            estado = Estado.SIN_CONFIRMACION;
        }
        return new EnvioOrdenSimuladaResponseDto(envio.getId(), entidades.id(envio.getOrden()),
                entidades.id(envio.getFuente()), entidades.id(envio.getMaquina()), envio.getCorrelacion(),
                envio.getContenido(), estado, envio.getCreadoEn(), envio.getEnviadoEn(), envio.getVenceEn(),
                envio.getRespuesta(), envio.getMotivo(), envio.getRespondidoEn());
    }

    private record ContenidoOrden(String correlacion, UUID ordenId, String codigo, UUID productoId, UUID versionId,
                                 BigDecimal cantidadObjetivo, LocalDate fechaObjetivo, UUID fuenteId,
                                 UUID maquinaId, String identificadorExterno) {
    }

    private record Confirmacion(String correlacion, Estado estado, String motivo) {
    }
}
