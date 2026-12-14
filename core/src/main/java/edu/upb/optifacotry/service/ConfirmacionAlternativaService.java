package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Opcion;
import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Tipo;
import edu.upb.optifacotry.repository.dto.request.ProgramarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto;
import edu.upb.optifacotry.repository.dto.response.DecisionAlternativaResponseDto;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto.Maquinas;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto.Material;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto.Programacion;
import edu.upb.optifacotry.repository.dto.response.ResultadoAplicacionAlternativaDto;
import edu.upb.optifacotry.repository.entity.AplicacionAlternativa;
import edu.upb.optifacotry.repository.entity.CambioAplicacion;
import edu.upb.optifacotry.repository.entity.EvaluacionInterrupcion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AplicacionAlternativaRepository;
import edu.upb.optifacotry.repository.repos.CambioAplicacionRepository;
import edu.upb.optifacotry.repository.repos.EvaluacionInterrupcionRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
public class ConfirmacionAlternativaService {
    private static final String APLICADA = "APLICADA";
    private static final String PENDIENTE = "PENDIENTE";
    private static final String ROL = "SUPERVISION_PRODUCCION";

    private final EvaluacionInterrupcionRepository evaluaciones;
    private final AplicacionAlternativaRepository aplicaciones;
    private final CambioAplicacionRepository cambios;
    private final OrdenProduccionRepository ordenes;
    private final LineaRepository lineas;
    private final DecisionAlternativaService decisiones;
    private final AlternativasGuardadas alternativas;
    private final ComparacionInterrupcionService comparaciones;
    private final CalculoAlternativasOperativas calculo;
    private final RecursosAplicacionAlternativa recursos;
    private final BloqueoSeguridadArea seguridad;
    private final BloqueoRecursosAlternativa bloqueoRecursos;
    private final ProgramacionOrdenService programacion;
    private final OrdenProduccionService ordenService;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JsonMapper json;

    public ConfirmacionAlternativaService(EvaluacionInterrupcionRepository evaluaciones,
            AplicacionAlternativaRepository aplicaciones, CambioAplicacionRepository cambios,
            OrdenProduccionRepository ordenes, LineaRepository lineas, DecisionAlternativaService decisiones,
            AlternativasGuardadas alternativas, ComparacionInterrupcionService comparaciones,
            CalculoAlternativasOperativas calculo, RecursosAplicacionAlternativa recursos, BloqueoSeguridadArea seguridad,
            BloqueoRecursosAlternativa bloqueoRecursos, ProgramacionOrdenService programacion,
            OrdenProduccionService ordenService, PermisosService permisos,
            EntidadesJpa entidades, JsonMapper json) {
        this.evaluaciones = evaluaciones;
        this.aplicaciones = aplicaciones;
        this.cambios = cambios;
        this.ordenes = ordenes;
        this.lineas = lineas;
        this.decisiones = decisiones;
        this.alternativas = alternativas;
        this.comparaciones = comparaciones;
        this.calculo = calculo;
        this.recursos = recursos;
        this.seguridad = seguridad;
        this.bloqueoRecursos = bloqueoRecursos;
        this.programacion = programacion;
        this.ordenService = ordenService;
        this.permisos = permisos;
        this.entidades = entidades;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PrevisualizacionAlternativaResponseDto previsualizar(UUID id, Instant inicioSolicitado) {
        var origen = origen(visible(id));
        return evaluar(origen, ordenVisible(origen.decision().ordenId()), inicioSolicitado, false);
    }

    @Transactional(readOnly = true)
    public Optional<ResultadoAplicacionAlternativaDto> consultar(UUID id) {
        var evaluacion = visible(id);
        var decision = decisiones.decisionDe(evaluacion);
        if (decision == null) return Optional.empty();
        ordenVisible(decision.ordenId());
        return aplicaciones.findFirstByEvaluacion_IdOrderByAplicadaEnDescIdDesc(id)
                .map(a -> resultado(a, decision));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResultadoAplicacionAlternativaDto aplicar(UUID id, String confirmacion, Instant inicioSolicitado) {
        visible(id);
        var evaluacion = entidades.bloquear(EvaluacionInterrupcion.class, id);
        entidades.refrescar(evaluacion);
        visible(id);
        var decision = decision(evaluacion);
        var orden = ordenes.bloquearVisible(decision.ordenId(), permisos.actorActual().areas())
                .orElseThrow(() -> new ResourceNotFoundException(decision.ordenId()));
        var anterior = aplicaciones.findFirstByEvaluacion_IdAndEstadoOrderByAplicadaEnDescIdDesc(id, APLICADA);
        var origen = anterior.isPresent() ? null : origen(evaluacion);
        var vista = anterior.isPresent() ? null : evaluar(origen, orden, inicioSolicitado, true);
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains(ROL)) {
            throw new ForbiddenOperationException("Se requiere Supervisión de Producción para aplicar la alternativa.");
        }
        if (!actor.areas().contains(entidades.id(orden.getArea()))) {
            throw new ResourceNotFoundException(decision.ordenId());
        }
        if (anterior.isPresent()) return resultado(anterior.get(), decision);

        if (coincideConConfirmacion(vista, confirmacion)) {
            bloqueoRecursos.protegerVerificacionFinal();
            // Todavía no hay escrituras de aplicación. Los bloqueos SQL siguen vigentes al releer las entidades.
            entidades.descartarLecturas();
            orden = ordenVisible(decision.ordenId());
            evaluacion = entidades.referencia(EvaluacionInterrupcion.class, id);
            vista = evaluar(origen, orden, inicioSolicitado, false);
        }

        boolean coincide = coincideConConfirmacion(vista, confirmacion);
        var aplicacion = new AplicacionAlternativa();
        aplicacion.setEvaluacion(evaluacion);
        aplicacion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        aplicacion.setAplicadaEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        aplicacion.setNuevaVerificacion(json.valueToTree(vista));
        aplicacion.setEstado(coincide ? APLICADA : PENDIENTE);
        aplicaciones.saveAndFlush(aplicacion);

        // El historial de la orden y la aplicación se confirman en la misma transacción.
        if (coincide) {
            try {
                programacion.guardarAlternativa(orden.getId(), solicitud(vista), aplicacion.getId());
            } catch (ConflictException | InvalidRequestException e) {
                throw new ConflictException("La programación y los recursos quedaron pendientes. " + e.getMessage());
            }
        }
        String motivo = coincide ? null : vista.confirmacion() == null
                ? "La verificación vigente impide aplicar los cambios."
                : "La programación o los recursos cambiaron. Revisa la nueva propuesta antes de confirmar.";
        registrar(aplicacion, "PROGRAMACION", orden.getId(), vista.propuesta(),
                coincide ? programacionActual(orden) : null, motivo);
        var uso = new Recursos(vista.maquinas(), vista.materiales());
        registrar(aplicacion, "RECURSOS", vista.propuesta().lineaId(), uso, coincide ? uso : null, motivo);
        return resultado(aplicacion, decision);
    }

    private boolean coincideConConfirmacion(PrevisualizacionAlternativaResponseDto vista, String confirmacion) {
        return vista.confirmacion() != null && vista.confirmacion().equals(confirmacion);
    }

    private PrevisualizacionAlternativaResponseDto evaluar(Origen origen, OrdenProduccion orden,
                                                            Instant inicioSolicitado, boolean bloquear) {
        var opcion = origen.opcion();
        var area = entidades.id(orden.getArea());
        var version = entidades.id(orden.getVersion());
        var anterior = programacionActual(orden);
        var restricciones = new TreeMap<String, String>();
        var faltantes = new TreeMap<String, String>();
        var avisos = new TreeMap<String, String>();
        if (!programacion.admiteAlternativa(orden.getEstado())) {
            restricciones.put("ESTADO_ORDEN", "La orden debe estar programada o pausada.");
        }

        var linea = lineas.findOne(LineaRepository.visibles(Set.of(area))
                .and((r, q, c) -> c.equal(r.get("id"), opcion.lineaId()))).orElse(null);
        if (linea == null || version == null) {
            faltantes.put("DESTINO", "No se pudo verificar la línea aprobada o la versión de la orden.");
        }
        if (version != null && (orden.getVersion().getProducto() == null
                || !Boolean.TRUE.equals(orden.getVersion().getProducto().getActivo()))) {
            restricciones.put("PRODUCTO", "La versión debe pertenecer a un producto activo.");
        }
        if (bloquear && linea != null && version != null && restricciones.isEmpty()) {
            try {
                ordenService.versionActiva(version);
                linea = entidades.bloquear(Linea.class, linea.getId());
                entidades.refrescar(linea);
                if (anterior.turnoId() != null) entidades.bloquear(Turno.class, anterior.turnoId());
                seguridad.bloquear(area);
            } catch (InvalidRequestException e) {
                restricciones.put("PRODUCTO", e.getMessage());
            }
        }

        var contexto = comparaciones.consultarContexto(orden.getId(), origen.contexto().paradaId());
        Instant inicio = null;
        Instant fin = null;
        List<Maquinas> maquinas = List.of();
        List<Material> materiales = List.of();
        if (linea != null && version != null) {
            var disponibilidad = inicioSolicitado == null ? opcion.disponibleDesde()
                    : inicioSolicitado.truncatedTo(ChronoUnit.MICROS);
            if (inicioSolicitado != null && opcion.disponibleDesde() != null && disponibilidad.isBefore(opcion.disponibleDesde())) {
                restricciones.put("INICIO_APROBADO", "El inicio solicitado debe respetar la disponibilidad aprobada.");
            }
            if (disponibilidad != null && disponibilidad.isAfter(contexto.evaluadaEn().plus(365, ChronoUnit.DAYS))) {
                restricciones.put("INICIO_HORIZONTE", "El inicio solicitado debe estar dentro de los próximos 365 días.");
                disponibilidad = null;
            }
            var vigente = calculo.evaluar(orden, contexto, linea,
                    new Opcion(opcion.nombre(), opcion.tipo(), opcion.lineaId(), disponibilidad, opcion.supuestos()));
            vigente.restricciones().properties().forEach(e -> restricciones.put(e.getKey(), e.getValue().asText()));
            vigente.faltantes().properties().forEach(e -> {
                switch (e.getKey()) {
                    case "CALIDAD", "PLAZO" -> avisos.put(e.getKey(), e.getValue().asText());
                    case "MATERIALES" -> { } // Se verifica el saldo de las reservas de la orden por separado.
                    default -> faltantes.put(e.getKey(), e.getValue().asText());
                }
            });
            inicio = vigente.inicio();
            fin = vigente.fin();
            if (opcion.tipo() == Tipo.ESPERAR_REPARACION && contexto.finParada() != null
                    && (disponibilidad == null || contexto.finParada().isAfter(disponibilidad))) {
                disponibilidad = contexto.finParada();
            }
            if (disponibilidad != null && !disponibilidad.isAfter(contexto.evaluadaEn())) {
                restricciones.put("INICIO_VENCIDO", "El inicio ya pasó. Indica un nuevo horario para verificar la misma alternativa.");
            }
            if (inicio != null && fin != null && fin.isAfter(inicio)) {
                maquinas = recursos.maquinas(version, linea.getId(), area, inicio, fin);
                if (maquinas.isEmpty() || maquinas.stream().anyMatch(m -> m.disponibles().isEmpty())) {
                    restricciones.put("RETORNO_MAQUINAS", "Falta una máquina verificable y habilitada para alguna operación.");
                }
                materiales = recursos.materiales(orden, version, contexto.cantidadPendiente(), fin, bloquear,
                        restricciones, faltantes);
                verificarProgramacion(orden, linea, area, version, anterior, inicio, fin, restricciones, faltantes);
            } else if (inicio != null && inicio.equals(fin)) {
                restricciones.put("SIN_PENDIENTE", "La orden ya no tiene producción pendiente para reprogramar.");
            }
        }
        var propuesta = new Programacion(opcion.lineaId(), linea == null ? opcion.linea() : linea.getNombre(),
                anterior.turnoId(), inicio, fin, null, orden.getEstado());
        var firma = restricciones.isEmpty() && faltantes.isEmpty() && inicio != null && fin != null
                ? huella(new Confirmacion(origen.decision(), anterior, propuesta, contexto.revisionAvance(),
                        contexto.cantidadPendiente(), version, new Recursos(maquinas, materiales), avisos)) : null;
        return new PrevisualizacionAlternativaResponseDto(origen.decision(), opcion.nombre(),
                origen.contexto().cantidadPendiente(), contexto.cantidadPendiente(), contexto.revisionAvance(),
                anterior, propuesta, opcion.inicioEstimado(), opcion.finalizacionEstimada(), maquinas, materiales,
                restricciones, faltantes, avisos, firma);
    }

    private void verificarProgramacion(OrdenProduccion orden, Linea linea, UUID area, UUID version, Programacion anterior,
                                       Instant inicio, Instant fin, Map<String, String> restricciones,
                                       Map<String, String> faltantes) {
        if (anterior.turnoId() == null) {
            faltantes.put("TURNO", "La orden requiere un turno vigente para programar la alternativa.");
            return;
        }
        try {
            programacion.verificarAlternativa(orden.getId(), area, version, new ProgramarOrdenRequestDto(linea.getId(),
                    anterior.turnoId(), inicio, fin, anterior.programadoEn(), null));
        } catch (ConflictException | InvalidRequestException e) {
            restricciones.put("VALIDACION_PROGRAMACION", e.getMessage());
        }
    }

    private ProgramarOrdenRequestDto solicitud(PrevisualizacionAlternativaResponseDto vista) {
        var propuesta = vista.propuesta();
        return new ProgramarOrdenRequestDto(propuesta.lineaId(), propuesta.turnoId(), propuesta.inicio(), propuesta.fin(),
                vista.anterior().programadoEn(), "Aplicación de la evaluación " + vista.decision().evaluacionId());
    }

    private void registrar(AplicacionAlternativa aplicacion, String entidad, UUID registro, Object propuesta,
                           Object realizado, String motivo) {
        var cambio = new CambioAplicacion();
        cambio.setAplicacion(aplicacion);
        cambio.setEntidad(entidad);
        cambio.setRegistroId(registro);
        cambio.setCambioPropuesto(json.valueToTree(propuesta));
        if (realizado != null) cambio.setCambioRealizado(json.valueToTree(realizado));
        cambio.setEstado(realizado == null ? PENDIENTE : "REALIZADO");
        cambio.setError(motivo);
        cambios.save(cambio);
    }

    private ResultadoAplicacionAlternativaDto resultado(AplicacionAlternativa aplicacion, DecisionAlternativaResponseDto decision) {
        var verificacion = aplicacion.getNuevaVerificacion();
        return new ResultadoAplicacionAlternativaDto(aplicacion.getId(), decision.evaluacionId(), decision.alternativaId(),
                entidades.id(aplicacion.getResponsable()), aplicacion.getAplicadaEn(), aplicacion.getEstado(),
                verificacion == null ? null : verificacion.get("restricciones"),
                verificacion == null ? null : verificacion.get("datosNoVerificables"),
                cambios.findByAplicacion_IdOrderByEntidadAscIdAsc(aplicacion.getId()).stream()
                        .map(c -> new ResultadoAplicacionAlternativaDto.Cambio(c.getEntidad(), c.getRegistroId(),
                                c.getCambioPropuesto(), c.getCambioRealizado(), c.getEstado(), c.getError())).toList());
    }

    private Programacion programacionActual(OrdenProduccion orden) {
        var linea = orden.getLinea();
        return new Programacion(entidades.id(linea), linea == null ? null : linea.getNombre(),
                entidades.id(orden.getTurno()), orden.getInicioProgramado(), orden.getFinProgramado(),
                orden.getProgramadoEn(), orden.getEstado());
    }

    private Origen origen(EvaluacionInterrupcion evaluacion) {
        var decision = decision(evaluacion);
        var comparacion = alternativas.recuperar(evaluacion)
                .orElseThrow(() -> new ConflictException("No se puede recuperar la comparación aprobada."));
        var opcion = comparacion.opciones().stream().filter(a -> a.id().equals(decision.alternativaId())).findFirst()
                .orElseThrow(() -> new ConflictException("No se puede recuperar la alternativa aprobada."));
        return new Origen(decision, comparacion.contexto(), opcion);
    }

    private DecisionAlternativaResponseDto decision(EvaluacionInterrupcion evaluacion) {
        var decision = decisiones.decisionDe(evaluacion);
        if (decision == null) throw new ConflictException("Se requiere una decisión aprobada y completa.");
        return decision;
    }

    private EvaluacionInterrupcion visible(UUID id) {
        var filtro = EvaluacionInterrupcionRepository.visibles(permisos.actorActual().areas());
        return evaluaciones.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private OrdenProduccion ordenVisible(UUID id) {
        var filtro = OrdenProduccionRepository.visibles(permisos.actorActual().areas());
        return ordenes.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private String huella(Confirmacion contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(contenido)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Origen(DecisionAlternativaResponseDto decision, ComparacionInterrupcionResponseDto.Contexto contexto,
                          ComparacionInterrupcionResponseDto.Opcion opcion) {
    }

    private record Recursos(List<Maquinas> maquinas, List<Material> materiales) {
    }

    private record Confirmacion(DecisionAlternativaResponseDto decision, Programacion anterior, Programacion propuesta,
                                long revision, java.math.BigDecimal pendiente, UUID version, Recursos recursos,
                                Map<String, String> avisos) {
    }
}
