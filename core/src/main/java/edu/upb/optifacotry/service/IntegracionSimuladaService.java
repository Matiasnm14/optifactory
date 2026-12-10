package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DatoSimuladoRequestDto;
import edu.upb.optifacotry.repository.dto.request.MedicionSimuladaDto;
import edu.upb.optifacotry.repository.dto.response.DatoSimuladoResponseDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaSimuladaResponseDto;
import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import edu.upb.optifacotry.repository.entity.EstadoOperativo;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.MedicionMaquina;
import edu.upb.optifacotry.repository.entity.MensajeRecibido;
import edu.upb.optifacotry.repository.repos.FuenteIntegracionRepository;
import edu.upb.optifacotry.repository.repos.EstadoOperativoRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.MedicionMaquinaRepository;
import edu.upb.optifacotry.repository.repos.MensajeRecibidoRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class IntegracionSimuladaService {
    private final FuenteIntegracionRepository fuentes;
    private final MaquinaRepository maquinas;
    private final MensajeRecibidoRepository mensajes;
    private final MedicionMaquinaRepository mediciones;
    private final EstadoOperativoRepository estados;
    private final PermisosService permisos;
    private final JsonMapper json;
    private final ComunicacionFuenteService comunicacion;

    public IntegracionSimuladaService(FuenteIntegracionRepository fuentes, MaquinaRepository maquinas,
            MensajeRecibidoRepository mensajes, MedicionMaquinaRepository mediciones,
            EstadoOperativoRepository estados,
            PermisosService permisos, JsonMapper json, ComunicacionFuenteService comunicacion) {
        this.fuentes = fuentes;
        this.maquinas = maquinas;
        this.mensajes = mensajes;
        this.mediciones = mediciones;
        this.estados = estados;
        this.permisos = permisos;
        this.json = json;
        this.comunicacion = comunicacion;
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
        boolean usaLista = dato.mediciones() != null;
        List<MedicionSimuladaDto> observaciones = normalizarMediciones(dato);
        dato = new DatoSimuladoRequestDto(dato.fuenteId(), dato.maquinaId(),
                limpiar(dato.identificadorExterno()), limpiar(dato.variable()), dato.valor(),
                limpiar(dato.unidad()), limpiar(dato.estado()), dato.origenEn(), usaLista ? observaciones : null);
        Maquina maquina = dato.maquinaId() == null ? null : maquinas.findById(dato.maquinaId()).orElse(null);
        FuenteIntegracion fuente = dato.fuenteId() == null ? null : fuentes.findById(dato.fuenteId()).orElse(null);
        if (maquina != null) {
            verificarArea(maquina);
        }
        Instant recibido = fuente == null ? Instant.now() : comunicacion.iniciarRecepcion(fuente.getId());
        String error = validar(dato, observaciones, fuente, maquina, recibido);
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
            for (var observacion : observaciones) {
                MedicionMaquina medicion = new MedicionMaquina();
                medicion.setMensaje(mensaje);
                medicion.setVariable(observacion.variable());
                medicion.setValor(observacion.valor());
                medicion.setUnidad(observacion.unidad());
                medicion.setOrigenEn(dato.origenEn());
                mediciones.save(medicion);
            }
            if (dato.estado() != null && !dato.estado().isBlank()) {
                var estado = new EstadoOperativo();
                estado.setMaquina(maquina);
                estado.setEstado(dato.estado());
                estado.setTipoFuente("SIMULADA");
                estado.setMensaje(mensaje);
                estado.setOrigenEn(dato.origenEn());
                estado.setRecibidoEn(recibido);
                estados.save(estado);
            }
            comunicacion.registrarValida(fuente.getId(), recibido);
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
                .map(mensaje -> respuesta(mensaje, variable.strip()))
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

    private List<MedicionSimuladaDto> normalizarMediciones(DatoSimuladoRequestDto dato) {
        if (dato.mediciones() != null) {
            return dato.mediciones().stream().map(m -> m == null ? null
                    : new MedicionSimuladaDto(limpiar(m.variable()), m.valor(), limpiar(m.unidad()))).toList();
        }
        if (dato.variable() != null && !dato.variable().isBlank()) {
            return List.of(new MedicionSimuladaDto(limpiar(dato.variable()), dato.valor(), limpiar(dato.unidad())));
        }
        return List.of();
    }

    private String validar(DatoSimuladoRequestDto dato, List<MedicionSimuladaDto> observaciones,
            FuenteIntegracion fuente, Maquina maquina, Instant recibido) {
        if (fuente == null || !"SIMULADA".equalsIgnoreCase(fuente.getTipo())) return "Fuente simulada inexistente o incorrecta";
        if (maquina == null) return "Máquina inexistente";
        if (!Boolean.TRUE.equals(maquina.getActivo())) return "Máquina inactiva";
        if (maquina.getFuente() == null || !fuente.getId().equals(maquina.getFuente().getId())) return "La máquina no pertenece a la fuente";
        if (dato.identificadorExterno() == null || dato.identificadorExterno().isBlank()) return "Falta identificador externo";
        if (maquina.getIdentificadorExterno() == null
                || !dato.identificadorExterno().equals(maquina.getIdentificadorExterno())) return "Identificador de máquina incorrecto";
        if (dato.origenEn() != null && dato.origenEn().isAfter(recibido)) return "La fecha de origen es futura";
        boolean tieneEstado = dato.estado() != null && !dato.estado().isBlank();
        if (dato.mediciones() != null && (dato.variable() != null || dato.valor() != null || dato.unidad() != null))
            return "No se pueden combinar mediciones con los campos individuales";
        if (observaciones.isEmpty() && !tieneEstado) return "Faltan mediciones y estado";
        var variables = new java.util.HashSet<String>();
        for (var observacion : observaciones) {
            if (observacion == null || observacion.variable() == null || observacion.variable().isBlank())
                return "Variable de medición obligatoria";
            if (!variables.add(observacion.variable())) return "Variable duplicada en el mensaje";
            var valor = observacion.valor();
            if (valor == null || valor.isNull() || (!valor.isNumber() && !valor.isBoolean() && !valor.isTextual()))
                return "Valor de variable inválido";
        }
        if (tieneEstado && !List.of("OPERANDO", "DISPONIBLE", "DETENIDA").contains(dato.estado()))
            return "Estado desconocido";
        return null;
    }

    private DatoSimuladoResponseDto respuesta(MensajeRecibido mensaje) {
        return respuesta(mensaje, null);
    }

    private DatoSimuladoResponseDto respuesta(MensajeRecibido mensaje, String variableSolicitada) {
        var contenido = mensaje.getContenido();
        List<MedicionSimuladaDto> observaciones = contenido == null ? List.of() : extraerMediciones(contenido);
        MedicionSimuladaDto principal = observaciones.stream()
                .filter(m -> variableSolicitada == null || variableSolicitada.equals(m.variable()))
                .findFirst().orElse(null);
        return new DatoSimuladoResponseDto(mensaje.getId(),
                mensaje.getFuente() == null ? null : mensaje.getFuente().getId(),
                mensaje.getMaquina() == null ? null : mensaje.getMaquina().getId(),
                mensaje.getIdentificadorExterno(),
                principal == null ? null : principal.variable(),
                principal == null ? null : principal.valor(),
                principal == null ? null : principal.unidad(),
                contenido == null ? null : contenido.path("estado").asText(null),
                mensaje.getOrigenEn(), mensaje.getRecibidoEn(), Boolean.TRUE.equals(mensaje.getValido()), mensaje.getError(), observaciones);
    }

    private List<MedicionSimuladaDto> extraerMediciones(JsonNode contenido) {
        JsonNode lista = contenido.path("mediciones");
        if (lista.isArray()) {
            var resultado = new java.util.ArrayList<MedicionSimuladaDto>();
            for (JsonNode item : lista) {
                if (item != null && !item.isNull()) resultado.add(new MedicionSimuladaDto(
                        item.path("variable").asText(null), item.get("valor"), item.path("unidad").asText(null)));
            }
            return resultado;
        }
        String variable = contenido.path("variable").asText(null);
        return variable == null || variable.isBlank() ? List.of() : List.of(new MedicionSimuladaDto(
                variable, contenido.get("valor"), contenido.path("unidad").asText(null)));
    }
}
