package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.repository.dto.request.ConsultaOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.CrearOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.FinalizarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.CancelarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.CerrarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.JustificarResultadoOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.OperacionConsolidacionRequestDto;
import edu.upb.optifacotry.repository.dto.request.OrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.PausarOrdenRequestDto;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.repository.dto.request.ProgramarOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.request.ReporteAvanceOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.AvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.EventoOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.FechasEjecucionOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialOrdenEventoResponseDto;
import edu.upb.optifacotry.repository.dto.response.LineasCompatiblesResponseDto;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.RecursosOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.ReporteAvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.RevisionFinalOrdenResponseDto;
import edu.upb.optifacotry.service.ConflictosProgramacionService;
import edu.upb.optifacotry.service.DisponibilidadProgramacionService;
import edu.upb.optifacotry.service.EjecucionOrdenService;
import edu.upb.optifacotry.service.EventoOrdenService;
import edu.upb.optifacotry.service.FinalizacionOrdenService;
import edu.upb.optifacotry.service.OrdenProduccionService;
import edu.upb.optifacotry.service.ProgramacionOrdenService;
import edu.upb.optifacotry.service.RecursosOrdenService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/ordenes-produccion")
public class OrdenProduccionController {

    private static final String REVISION_EJECUCION = "X-Revision-Ejecucion";
    private static final String CONFIRMAR_LINEA_COMPARTIDA = "X-Confirmar-Linea-Compartida";

    private final OrdenProduccionService service;
    private final DisponibilidadProgramacionService disponibilidad;
    private final ConflictosProgramacionService conflictos;
    private final ProgramacionOrdenService programacion;
    private final EventoOrdenService eventos;
    private final EjecucionOrdenService ejecucion;
    private final FinalizacionOrdenService finalizacion;
    private final RecursosOrdenService recursos;

    public OrdenProduccionController(OrdenProduccionService service, DisponibilidadProgramacionService disponibilidad,
                                     ConflictosProgramacionService conflictos, ProgramacionOrdenService programacion,
                                     EventoOrdenService eventos, EjecucionOrdenService ejecucion,
                                     FinalizacionOrdenService finalizacion, RecursosOrdenService recursos) {
        this.service = service;
        this.disponibilidad = disponibilidad;
        this.conflictos = conflictos;
        this.programacion = programacion;
        this.eventos = eventos;
        this.ejecucion = ejecucion;
        this.finalizacion = finalizacion;
        this.recursos = recursos;
    }

    @GetMapping
    public PagedModel<OrdenProduccionResponseDto> findAll(@ModelAttribute ConsultaOrdenProduccionRequestDto consulta,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return new PagedModel<>(service.findAll(consulta, pageable));
    }

    @GetMapping("/{id}")
    public OrdenProduccionResponseDto findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/{id}/historial")
    public PagedModel<HistorialOrdenEventoResponseDto> historialCompleto(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(eventos.historialCompleto(id, pageable));
    }

    @GetMapping("/{id}/asignaciones")
    public PagedModel<RecursosOrdenResponseDto.Asignacion> asignaciones(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(recursos.asignaciones(id, pageable));
    }

    @GetMapping("/{id}/reservas")
    public PagedModel<RecursosOrdenResponseDto.Reserva> reservas(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(recursos.reservas(id, pageable));
    }

    @GetMapping("/{id}/paradas")
    public PagedModel<RecursosOrdenResponseDto.Parada> paradas(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(recursos.paradas(id, pageable));
    }

    @GetMapping("/{id}/lineas-compatibles")
    public LineasCompatiblesResponseDto obtenerLineasCompatibles(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = {"nombre", "id"}) Pageable pageable) {
        return service.obtenerLineasCompatibles(id, pageable);
    }

    @GetMapping("/{id}/disponibilidad-programacion")
    public DisponibilidadProgramacionResponseDto consultarDisponibilidadProgramacion(@PathVariable UUID id,
            @RequestParam UUID lineaId, @RequestParam Instant inicioProgramado, @RequestParam Instant finProgramado) {
        return disponibilidad.consultar(id, lineaId, inicioProgramado, finProgramado);
    }

    @GetMapping("/{id}/conflictos-programacion")
    public ConflictosProgramacionResponseDto consultarConflictosProgramacion(@PathVariable UUID id,
            @RequestParam UUID lineaId, @RequestParam Instant inicioProgramado, @RequestParam Instant finProgramado,
            @PageableDefault(size = 20) Pageable pageable) {
        return conflictos.consultar(id, lineaId, inicioProgramado, finProgramado, pageable);
    }

    @PutMapping("/{id}/programacion")
    public OrdenProduccionResponseDto guardarProgramacion(@PathVariable UUID id,
            @Valid @RequestBody ProgramarOrdenRequestDto request) {
        return programacion.guardar(id, request);
    }

    @PostMapping("/{id}/iniciar")
    public ResponseEntity<OrdenProduccionResponseDto> iniciar(@PathVariable UUID id,
            @RequestHeader(REVISION_EJECUCION) long revisionEsperada,
            @RequestHeader(name = CONFIRMAR_LINEA_COMPARTIDA, required = false) UUID lineaConfirmadaId) {
        return respuestaEjecucion(ejecucion.iniciar(id, revisionEsperada, lineaConfirmadaId));
    }

    @PostMapping("/{id}/pausar")
    public ResponseEntity<OrdenProduccionResponseDto> pausar(@PathVariable UUID id,
            @RequestHeader(REVISION_EJECUCION) long revisionEsperada, @RequestBody PausarOrdenRequestDto request) {
        if (request.motivo() == null || !request.motivo().isString()) {
            throw new InvalidRequestException("El motivo debe enviarse como texto.");
        }
        return respuestaEjecucion(ejecucion.pausar(id, request.motivo().stringValue(), revisionEsperada));
    }

    @PostMapping("/{id}/reanudar")
    public ResponseEntity<OrdenProduccionResponseDto> reanudar(@PathVariable UUID id,
            @RequestHeader(REVISION_EJECUCION) long revisionEsperada,
            @RequestHeader(name = CONFIRMAR_LINEA_COMPARTIDA, required = false) UUID lineaConfirmadaId) {
        return respuestaEjecucion(ejecucion.reanudar(id, revisionEsperada, lineaConfirmadaId));
    }

    @PostMapping("/{id}/finalizar")
    public OrdenProduccionResponseDto finalizar(@PathVariable UUID id,
            @RequestHeader(REVISION_EJECUCION) long revisionEsperada,
            @RequestBody(required = false) FinalizarOrdenRequestDto request) {
        return finalizacion.finalizar(id, revisionEsperada, request == null ? null : request.motivo());
    }

    @GetMapping("/{id}/revision-final")
    public RevisionFinalOrdenResponseDto revisionFinal(@PathVariable UUID id) {
        return finalizacion.consultar(id);
    }

    @PostMapping("/{id}/cerrar")
    public OrdenProduccionResponseDto cerrar(@PathVariable UUID id, @Valid @RequestBody CerrarOrdenRequestDto request) {
        return finalizacion.cerrar(id, request);
    }

    @PostMapping("/{id}/cancelar")
    public OrdenProduccionResponseDto cancelar(@PathVariable UUID id, @Valid @RequestBody CancelarOrdenRequestDto request) {
        return finalizacion.cancelar(id, request);
    }

    @PutMapping("/{id}/revision-final/justificacion")
    public RevisionFinalOrdenResponseDto justificarResultado(@PathVariable UUID id,
            @Valid @RequestBody JustificarResultadoOrdenRequestDto request) {
        return finalizacion.justificar(id, request);
    }

    private ResponseEntity<OrdenProduccionResponseDto> respuestaEjecucion(EjecucionOrdenService.Transicion resultado) {
        return ResponseEntity.ok()
                .header(REVISION_EJECUCION, Long.toString(resultado.revisionEjecucion()))
                .body(resultado.orden());
    }

    @GetMapping("/{id}/ejecucion")
    public FechasEjecucionOrdenResponseDto fechasEjecucion(@PathVariable UUID id) {
        return eventos.fechasEjecucion(id);
    }

    @GetMapping("/{id}/ejecucion/historial")
    public PagedModel<EventoOrdenResponseDto> historialEjecucion(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return new PagedModel<>(eventos.historialEjecucion(id, pageable));
    }

    @GetMapping("/programacion/zona-horaria")
    public Map<String, String> zonaHorariaProgramacion() {
        return Map.of("zonaHoraria", programacion.zonaHoraria());
    }

    @GetMapping("/programacion/periodo")
    public ProgramacionOrdenService.PeriodoProgramacion resolverPeriodoProgramacion(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime fin,
            @RequestParam(required = false) Instant inicioInstante, @RequestParam(required = false) Instant finInstante) {
        return programacion.resolverPeriodo(inicio, fin, inicioInstante, finInstante);
    }

    @GetMapping("/{id}/programacion/historial")
    public PagedModel<EventoOrdenResponseDto> historialProgramacion(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = {"ocurridoEn", "id"}, direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(eventos.historialProgramacion(id, pageable));
    }

    @GetMapping("/{id}/avance")
    public AvanceOrdenResponseDto obtenerAvance(@PathVariable UUID id) {
        return service.obtenerAvance(id);
    }

    @GetMapping("/{id}/avance/reportes")
    public PagedModel<ReporteAvanceOrdenResponseDto> historialAvance(@PathVariable UUID id,
            @PageableDefault(size = 20, sort = "revision", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(service.historialAvance(id, pageable));
    }

    @PostMapping("/{id}/avance/reportes")
    @ResponseStatus(CREATED)
    public ReporteAvanceOrdenResponseDto registrarReporte(@PathVariable UUID id,
            @Valid @RequestBody ReporteAvanceOrdenRequestDto request) {
        return service.registrarReporte(id, request);
    }

    @PutMapping("/{id}/operacion-consolidacion")
    @ResponseStatus(NO_CONTENT)
    public void configurarOperacionConsolidacion(@PathVariable UUID id,
            @Valid @RequestBody OperacionConsolidacionRequestDto request) {
        service.configurarOperacionConsolidacion(id, request.operacionOrdenId());
    }

    @PostMapping
    public ResponseEntity<OrdenProduccionResponseDto> create(@Valid @RequestBody CrearOrdenProduccionRequestDto request) {
        OrdenProduccionResponseDto response = service.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment(response.id().toString()).build().toUri()).body(response);
    }

    @PutMapping("/{id}")
    public OrdenProduccionResponseDto update(@PathVariable UUID id, @Valid @RequestBody OrdenProduccionRequestDto request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
