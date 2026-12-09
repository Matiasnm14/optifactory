package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DatoSimuladoRequestDto;
import edu.upb.optifacotry.repository.dto.response.DatoSimuladoResponseDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaSimuladaResponseDto;
import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.MedicionMaquina;
import edu.upb.optifacotry.repository.entity.MensajeRecibido;
import edu.upb.optifacotry.repository.repos.FuenteIntegracionRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.MedicionMaquinaRepository;
import edu.upb.optifacotry.repository.repos.MensajeRecibidoRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class IntegracionSimuladaService {
    private final FuenteIntegracionRepository fuentes;
    private final MaquinaRepository maquinas;
    private final MensajeRecibidoRepository mensajes;
    private final MedicionMaquinaRepository mediciones;
    private final PermisosService permisos;
    private final JsonMapper json;

    public IntegracionSimuladaService(FuenteIntegracionRepository fuentes, MaquinaRepository maquinas,
            MensajeRecibidoRepository mensajes, MedicionMaquinaRepository mediciones,
            PermisosService permisos, JsonMapper json) {
        this.fuentes = fuentes;
        this.maquinas = maquinas;
        this.mensajes = mensajes;
        this.mediciones = mediciones;
        this.permisos = permisos;
        this.json = json;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public List<MaquinaSimuladaResponseDto> maquinasDisponibles() {
        var filtro = MaquinaRepository.visibles(permisos.actorActual().areas()).and((raiz, consulta, criterios) -> {
            var fuente = raiz.join("fuente");
            return criterios.and(criterios.isTrue(raiz.get("activo")),
                    criterios.equal(criterios.upper(fuente.get("tipo")), "SIMULADA"),
                    criterios.isNotNull(raiz.get("identificadorExterno")),
                    criterios.notEqual(raiz.get("identificadorExterno"), ""));
        });
        return maquinas.findAll(filtro).stream()
                .map(maquina -> new MaquinaSimuladaResponseDto(maquina.getId(), maquina.getCodigo(),
                        maquina.getNombre(), maquina.getFuente().getId(), maquina.getIdentificadorExterno()))
                .toList();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public DatoSimuladoResponseDto recibir(DatoSimuladoRequestDto dato) {
        if (dato == null) {
            throw new InvalidRequestException("El mensaje no puede ser nulo.");
        }
        dato = new DatoSimuladoRequestDto(dato.fuenteId(), dato.maquinaId(),
                limpiar(dato.identificadorExterno()), limpiar(dato.variable()), dato.valor(),
                limpiar(dato.unidad()), limpiar(dato.estado()), dato.origenEn());
        Instant recibido = Instant.now();
        Maquina maquina = dato.maquinaId() == null ? null : maquinas.findById(dato.maquinaId()).orElse(null);
        FuenteIntegracion fuente = dato.fuenteId() == null ? null : fuentes.findById(dato.fuenteId()).orElse(null);
        if (maquina != null) {
            verificarArea(maquina);
        }
        String error = validar(dato, fuente, maquina, recibido);
        MensajeRecibido mensaje = new MensajeRecibido();
        mensaje.setFuente(fuente);
        mensaje.setMaquina(maquina);
        mensaje.setIdentificadorExterno(dato.identificadorExterno());
        mensaje.setContenido(json.valueToTree(dato));
        mensaje.setOrigenEn(dato.origenEn());
        mensaje.setRecibidoEn(recibido);
        mensaje.setValido(error == null);
        mensaje.setError(error);
        mensajes.saveAndFlush(mensaje);
        if (error == null) {
            if (dato.variable() != null && !dato.variable().isBlank()) {
                MedicionMaquina medicion = new MedicionMaquina();
                medicion.setMensaje(mensaje);
                medicion.setVariable(dato.variable().strip());
                medicion.setValor(dato.valor());
                medicion.setUnidad(dato.unidad() == null ? null : dato.unidad().strip());
                medicion.setOrigenEn(dato.origenEn());
                mediciones.save(medicion);
            }
            fuentes.registrarComunicacionValida(fuente.getId(), recibido);
        }
        return respuesta(mensaje);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public List<DatoSimuladoResponseDto> historial(UUID maquinaId) {
        Maquina maquina = maquinas.findById(maquinaId).orElseThrow(() -> new ResourceNotFoundException(maquinaId));
        verificarArea(maquina);
        return mensajes.findTop100ByMaquinaIdOrderByRecibidoEnDescIdDesc(maquinaId).stream()
                .map(this::respuesta).toList();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public DatoSimuladoResponseDto ultimoValido(UUID maquinaId, String variable) {
        if (variable == null || variable.isBlank()) {
            throw new InvalidRequestException("La variable es obligatoria.");
        }
        Maquina maquina = maquinas.findById(maquinaId).orElseThrow(() -> new ResourceNotFoundException(maquinaId));
        verificarArea(maquina);
        return mensajes.ultimoValorValido(maquinaId, variable.strip())
                .map(this::respuesta)
                .orElseThrow(() -> new ResourceNotFoundException(maquinaId));
    }

    private void verificarArea(Maquina maquina) {
        AmbitoAreas.verificar(permisos.actorActual().areas(), () -> AmbitoAreas.presentes(
                maquina.getLinea() == null || maquina.getLinea().getArea() == null ? null
                        : maquina.getLinea().getArea().getId()));
    }

    private String limpiar(String valor) {
        return valor == null ? null : valor.strip();
    }

    private String validar(DatoSimuladoRequestDto dato, FuenteIntegracion fuente, Maquina maquina, Instant recibido) {
        if (fuente == null || !"SIMULADA".equalsIgnoreCase(fuente.getTipo())) return "Fuente simulada inexistente o incorrecta";
        if (maquina == null) return "Máquina inexistente";
        if (!Boolean.TRUE.equals(maquina.getActivo())) return "Máquina inactiva";
        if (maquina.getFuente() == null || !fuente.getId().equals(maquina.getFuente().getId())) return "La máquina no pertenece a la fuente";
        if (dato.identificadorExterno() == null || dato.identificadorExterno().isBlank()) return "Falta identificador externo";
        if (maquina.getIdentificadorExterno() == null
                || !dato.identificadorExterno().equals(maquina.getIdentificadorExterno())) return "Identificador de máquina incorrecto";
        if (dato.origenEn() != null && dato.origenEn().isAfter(recibido)) return "La fecha de origen es futura";
        boolean tieneVariable = dato.variable() != null && !dato.variable().isBlank();
        boolean tieneEstado = dato.estado() != null && !dato.estado().isBlank();
        if (!tieneVariable && !tieneEstado) return "Faltan variable y estado";
        if (tieneVariable && (dato.valor() == null || dato.valor().isNull()
                || (!dato.valor().isNumber() && !dato.valor().isBoolean() && !dato.valor().isTextual())))
            return "Valor de variable inválido";
        if (tieneEstado && !List.of("OPERANDO", "DISPONIBLE", "DETENIDA").contains(dato.estado()))
            return "Estado desconocido";
        return null;
    }

    private DatoSimuladoResponseDto respuesta(MensajeRecibido mensaje) {
        var contenido = mensaje.getContenido();
        return new DatoSimuladoResponseDto(mensaje.getId(),
                mensaje.getFuente() == null ? null : mensaje.getFuente().getId(),
                mensaje.getMaquina() == null ? null : mensaje.getMaquina().getId(),
                mensaje.getIdentificadorExterno(),
                contenido == null ? null : contenido.path("variable").asText(null),
                contenido == null ? null : contenido.get("valor"),
                contenido == null ? null : contenido.path("unidad").asText(null),
                contenido == null ? null : contenido.path("estado").asText(null),
                mensaje.getOrigenEn(), mensaje.getRecibidoEn(), Boolean.TRUE.equals(mensaje.getValido()), mensaje.getError());
    }
}
