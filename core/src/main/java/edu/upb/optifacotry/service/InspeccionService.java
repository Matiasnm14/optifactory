package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.InspeccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.MuestraInspeccionRequestDto;
import edu.upb.optifacotry.repository.dto.response.DetalleInspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.InspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.MuestraInspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.ResultadoInspeccionResponseDto;
import edu.upb.optifacotry.repository.entity.ControlInspeccion;
import edu.upb.optifacotry.repository.entity.Inspeccion;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.MuestraInspeccion;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.ControlCalidadRepository;
import edu.upb.optifacotry.repository.repos.ControlInspeccionRepository;
import edu.upb.optifacotry.repository.repos.InspeccionRepository;
import edu.upb.optifacotry.repository.repos.LoteRepository;
import edu.upb.optifacotry.repository.repos.MuestraInspeccionRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.ResultadoInspeccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class InspeccionService {

    private final InspeccionRepository repository;
    private final OrdenProduccionRepository ordenes;
    private final LoteRepository lotes;
    private final MuestraInspeccionRepository muestras;
    private final ResultadoInspeccionRepository resultados;
    private final ControlCalidadRepository catalogo;
    private final ControlInspeccionRepository controles;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final ContextoInspeccion contexto;

    public InspeccionService(InspeccionRepository repository, OrdenProduccionRepository ordenes, LoteRepository lotes,
                             MuestraInspeccionRepository muestras, ResultadoInspeccionRepository resultados,
                             ControlCalidadRepository catalogo, ControlInspeccionRepository controles,
                             PermisosService permisos, EntidadesJpa entidades, ContextoInspeccion contexto) {
        this.repository = repository;
        this.ordenes = ordenes;
        this.lotes = lotes;
        this.muestras = muestras;
        this.resultados = resultados;
        this.catalogo = catalogo;
        this.controles = controles;
        this.permisos = permisos;
        this.entidades = entidades;
        this.contexto = contexto;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true)
    public Page<InspeccionResponseDto> findAll(Pageable pageable) {
        var areas = permisos.actorActual().areas();
        var pagina = repository.findAll(InspeccionRepository.visibles(areas), pageable);
        var ids = pagina.stream().map(i -> entidades.id(i.getLote())).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return pagina.map(this::toResponse);
        var codigos = lotes.findAll(LoteRepository.visibles(areas).and((r, q, cb) -> r.get("id").in(ids)))
                .stream().filter(l -> l.getCodigo() != null).collect(Collectors.toMap(Lote::getId, Lote::getCodigo));
        return pagina.map(i -> toResponse(i, codigos.get(entidades.id(i.getLote()))));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DetalleInspeccionResponseDto findById(UUID id) {
        var inspeccion = contexto.buscarVisible(id, permisos.actorActual().areas());
        var mediciones = resultados.findByInspeccion_IdOrderByControl_IdAscIdAsc(id).stream()
                .map(resultado -> ResultadoInspeccionService.toResponse(resultado, entidades)).toList();
        var porMuestra = mediciones.stream().filter(resultado -> resultado.muestraId() != null)
                .collect(Collectors.groupingBy(ResultadoInspeccionResponseDto::muestraId));
        var muestrasRegistradas = muestras.findByInspeccion_IdOrderByNumero(id).stream()
                .map(muestra -> toResponse(muestra, porMuestra.getOrDefault(muestra.getId(), List.of()))).toList();
        var reglas = controles.findByInspeccion_IdOrderByNombreAscIdAsc(id).stream()
                .map(control -> new DetalleInspeccionResponseDto.Control(entidades.id(control.getControl()),
                        control.getNombre(), control.getUnidad(), control.getCriterio(), control.isObligatorio())).toList();
        var historicos = mediciones.stream().filter(resultado -> resultado.muestraId() == null).toList();
        return new DetalleInspeccionResponseDto(id, entidades.id(inspeccion.getOrden()), entidades.id(inspeccion.getLote()),
                entidades.id(inspeccion.getInspector()), inspeccion.getRealizadaEn(), inspeccion.getCantidadMuestras(),
                inspeccion.getEstado(), inspeccion.isRegistroPorMuestras(), muestrasRegistradas.size(), reglas,
                muestrasRegistradas, historicos);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public InspeccionResponseDto create(InspeccionRequestDto request) {
        if ((request.ordenId() == null) == (request.loteId() == null)) {
            throw new InvalidRequestException("Indique una orden o un lote para la inspección.");
        }
        var actor = permisos.actorActual();
        var inspeccion = new Inspeccion();
        if (request.ordenId() != null) {
            inspeccion.setOrden(ordenes.findById(request.ordenId())
                    .orElseThrow(() -> new ResourceNotFoundException(request.ordenId())));
        } else {
            inspeccion.setLote(lotes.findById(request.loteId())
                    .orElseThrow(() -> new ResourceNotFoundException(request.loteId())));
        }
        contexto.verificarAreas(inspeccion, actor.areas());
        inspeccion.setInspector(entidades.referencia(Usuario.class, actor.usuarioId()));
        inspeccion.setRealizadaEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        inspeccion.setCantidadMuestras(request.cantidadMuestras());
        inspeccion.setEstado(ContextoInspeccion.PENDIENTE);
        inspeccion.setRegistroPorMuestras(true);
        var guardada = repository.save(inspeccion);
        guardarControles(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public InspeccionResponseDto update(UUID id, InspeccionRequestDto request) {
        var inspeccion = contexto.bloquearParaEditar(id, permisos.actorActual().areas());
        if (!Objects.equals(request.ordenId(), entidades.id(inspeccion.getOrden()))
                || !Objects.equals(request.loteId(), entidades.id(inspeccion.getLote()))) {
            throw new InvalidRequestException("El origen de una inspección registrada es fijo.");
        }
        if (muestras.existsByInspeccion_IdAndNumeroGreaterThan(id, request.cantidadMuestras())) {
            throw new ConflictException("La cantidad prevista debe incluir el número de cada muestra registrada.");
        }
        inspeccion.setCantidadMuestras(request.cantidadMuestras());
        return toResponse(inspeccion);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public void delete(UUID id) {
        var inspeccion = contexto.bloquearParaEditar(id, permisos.actorActual().areas());
        repository.delete(inspeccion);
        repository.flush();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public MuestraInspeccionResponseDto registrarMuestra(UUID id, MuestraInspeccionRequestDto request) {
        var inspeccion = contexto.bloquearParaEditar(id, permisos.actorActual().areas());
        int numero = request.numero();
        if (numero > inspeccion.getCantidadMuestras()) {
            throw new InvalidRequestException("El número de muestra supera la cantidad prevista.");
        }
        if (muestras.existsByInspeccion_IdAndNumero(id, numero)) {
            throw new ConflictException("Ya existe ese número de muestra en la inspección.");
        }
        var muestra = new MuestraInspeccion();
        muestra.setInspeccion(inspeccion);
        muestra.setNumero(numero);
        return toResponse(muestras.save(muestra), List.of());
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MuestraInspeccionResponseDto consultarMuestra(UUID id, UUID muestraId) {
        contexto.buscarVisible(id, permisos.actorActual().areas());
        var muestra = muestras.findByIdAndInspeccion_Id(muestraId, id)
                .orElseThrow(() -> new ResourceNotFoundException(muestraId));
        var mediciones = resultados.findByMuestra_IdOrderByControl_IdAscIdAsc(muestraId).stream()
                .map(resultado -> ResultadoInspeccionService.toResponse(resultado, entidades)).toList();
        return toResponse(muestra, mediciones);
    }

    private void guardarControles(Inspeccion inspeccion) {
        var origen = ContextoInspeccion.operacionOrigen(inspeccion);
        OrdenProduccion orden = origen == null ? inspeccion.getOrden() : origen.getOrden();
        var operacion = origen == null ? null : origen.getOperacionProducto();
        UUID versionId = entidades.id(orden.getVersion());
        if (versionId == null && operacion != null) {
            versionId = entidades.id(operacion.getVersion());
        }
        for (var control : catalogo.findAplicables(versionId, orden.getId(), inspeccion.getLote() != null,
                entidades.id(operacion))) {
            var aplicado = new ControlInspeccion();
            aplicado.setInspeccion(inspeccion);
            aplicado.setControl(control);
            aplicado.setNombre(control.getNombre());
            aplicado.setUnidad(control.getUnidad() == null || control.getUnidad().isBlank() ? null : control.getUnidad().strip());
            aplicado.setCriterio(control.getCriterio());
            aplicado.setObligatorio(Boolean.TRUE.equals(control.getObligatorio()));
            controles.save(aplicado);
        }
    }

    private InspeccionResponseDto toResponse(Inspeccion inspeccion) {
        return toResponse(inspeccion, null);
    }

    private InspeccionResponseDto toResponse(Inspeccion inspeccion, String codigoLote) {
        return new InspeccionResponseDto(inspeccion.getId(), entidades.id(inspeccion.getOrden()),
                entidades.id(inspeccion.getLote()), entidades.id(inspeccion.getInspector()), inspeccion.getRealizadaEn(),
                inspeccion.getCantidadMuestras(), inspeccion.getEstado(), codigoLote);
    }

    private MuestraInspeccionResponseDto toResponse(MuestraInspeccion muestra, List<ResultadoInspeccionResponseDto> mediciones) {
        return new MuestraInspeccionResponseDto(muestra.getId(), entidades.id(muestra.getInspeccion()), muestra.getNumero(),
                List.copyOf(mediciones));
    }
}
