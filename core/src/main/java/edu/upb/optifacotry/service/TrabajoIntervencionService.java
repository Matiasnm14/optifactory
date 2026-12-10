package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.TrabajoIntervencionRequestDto;
import edu.upb.optifacotry.repository.dto.response.TrabajoIntervencionResponseDto;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.HistorialEstadoIntervencion;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.RepuestoTrabajoIntervencion;
import edu.upb.optifacotry.repository.entity.TrabajoIntervencion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.ArticuloRepository;
import edu.upb.optifacotry.repository.repos.HistorialEstadoIntervencionRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.RepuestoTrabajoIntervencionRepository;
import edu.upb.optifacotry.repository.repos.TrabajoIntervencionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TrabajoIntervencionService {
    private final IntervencionRepository intervenciones;
    private final TrabajoIntervencionRepository trabajos;
    private final RepuestoTrabajoIntervencionRepository repuestos;
    private final ArticuloRepository articulos;
    private final HistorialEstadoIntervencionRepository historial;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public TrabajoIntervencionService(IntervencionRepository intervenciones, TrabajoIntervencionRepository trabajos,
            RepuestoTrabajoIntervencionRepository repuestos, ArticuloRepository articulos,
            HistorialEstadoIntervencionRepository historial, PermisosService permisos, EntidadesJpa entidades) {
        this.intervenciones = intervenciones;
        this.trabajos = trabajos;
        this.repuestos = repuestos;
        this.articulos = articulos;
        this.historial = historial;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public TrabajoIntervencionResponseDto registrar(UUID id, TrabajoIntervencionRequestDto request) {
        var actor = permisos.actorActual();
        comprobarVisible(id, actor.areas());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, id);
        comprobarVisible(id, actor.areas());
        List<TrabajoIntervencionRequestDto.Repuesto> solicitados = request.repuestos() == null
                ? List.of() : request.repuestos();
        Set<UUID> ids = new HashSet<>();
        for (var repuesto : solicitados) {
            if (!ids.add(repuesto.articuloId())) {
                throw new InvalidRequestException("Cada artículo puede aparecer una sola vez en el trabajo.");
            }
        }
        var existente = trabajos.findByIntervencion_IdAndClaveOperacion(id, request.claveOperacion());
        if (existente.isPresent()) {
            var anterior = toResponse(existente.get());
            var cantidades = anterior.repuestos().stream().collect(Collectors.toMap(
                    TrabajoIntervencionResponseDto.Repuesto::articuloId,
                    TrabajoIntervencionResponseDto.Repuesto::cantidad));
            boolean mismosRepuestos = cantidades.size() == solicitados.size()
                    && solicitados.stream().allMatch(r -> cantidades.containsKey(r.articuloId())
                            && cantidades.get(r.articuloId()).compareTo(r.cantidad()) == 0);
            if (!anterior.diagnostico().equals(request.diagnostico().strip())
                    || !anterior.actividades().equals(request.actividades().strip()) || !mismosRepuestos) {
                throw new ConflictException("La clave de operación ya corresponde a otro trabajo.");
            }
            return anterior;
        }
        String estado = intervencion.getEstado();
        if (!EstadoIntervencion.ASIGNADA.name().equals(estado) && !EstadoIntervencion.EN_CURSO.name().equals(estado)) {
            throw new ConflictException("Solo se puede registrar trabajo en una intervención asignada o en curso.");
        }
        List<Articulo> articulosValidos = solicitados.stream().map(r -> {
            Articulo articulo = articulos.findById(r.articuloId())
                    .orElseThrow(() -> new ConflictException("El artículo indicado no existe."));
            if (!Boolean.TRUE.equals(articulo.getActivo()) || articulo.getUnidad() == null || articulo.getUnidad().isBlank()) {
                throw new InvalidRequestException("El repuesto debe ser un artículo activo con unidad registrada.");
            }
            return articulo;
        }).toList();
        Instant fecha = Instant.now();
        Usuario responsable = entidades.referencia(Usuario.class, actor.usuarioId());
        TrabajoIntervencion trabajo = new TrabajoIntervencion();
        trabajo.setIntervencion(intervencion);
        trabajo.setClaveOperacion(request.claveOperacion());
        trabajo.setDiagnostico(request.diagnostico().strip());
        trabajo.setActividades(request.actividades().strip());
        trabajo.setResponsable(responsable);
        trabajo.setRegistradoEn(fecha);
        trabajos.saveAndFlush(trabajo);
        for (int i = 0; i < solicitados.size(); i++) {
            var item = new RepuestoTrabajoIntervencion();
            item.setTrabajo(trabajo);
            item.setArticulo(articulosValidos.get(i));
            item.setCantidad(solicitados.get(i).cantidad());
            item.setUnidad(articulosValidos.get(i).getUnidad().strip());
            repuestos.save(item);
        }
        if (EstadoIntervencion.ASIGNADA.name().equals(estado)) {
            intervencion.setEstado(EstadoIntervencion.EN_CURSO.name());
            var cambio = new HistorialEstadoIntervencion();
            cambio.setIntervencion(intervencion);
            cambio.setEstadoAnterior(estado);
            cambio.setEstadoNuevo(EstadoIntervencion.EN_CURSO.name());
            cambio.setResponsable(responsable);
            cambio.setCambiadoEn(fecha);
            historial.save(cambio);
        }
        intervencion.setDiagnostico(trabajo.getDiagnostico());
        intervencion.setActividades(trabajo.getActividades());
        repuestos.flush();
        historial.flush();
        intervenciones.flush();
        return toResponse(trabajo);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<TrabajoIntervencionResponseDto> listar(UUID id, Pageable pageable) {
        comprobarVisible(id, permisos.actorActual().areas());
        var pagina = trabajos.findByIntervencion_Id(id, pageable);
        if (pagina.isEmpty()) return pagina.map(t -> toResponse(t, List.of()));
        var ids = pagina.getContent().stream().map(TrabajoIntervencion::getId).toList();
        var porTrabajo = repuestos.findByTrabajo_IdInOrderById(ids).stream()
                .collect(Collectors.groupingBy(r -> entidades.id(r.getTrabajo())));
        return pagina.map(t -> toResponse(t, porTrabajo.getOrDefault(t.getId(), List.of())));
    }

    private void comprobarVisible(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas)
                .and((r, q, c) -> c.equal(r.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }

    private TrabajoIntervencionResponseDto toResponse(TrabajoIntervencion trabajo) {
        return toResponse(trabajo, repuestos.findByTrabajo_IdOrderById(trabajo.getId()));
    }

    private TrabajoIntervencionResponseDto toResponse(TrabajoIntervencion trabajo,
            List<RepuestoTrabajoIntervencion> registros) {
        var items = registros.stream()
                .map(r -> new TrabajoIntervencionResponseDto.Repuesto(entidades.id(r.getArticulo()),
                        r.getCantidad(), r.getUnidad())).toList();
        return new TrabajoIntervencionResponseDto(trabajo.getId(), entidades.id(trabajo.getIntervencion()),
                trabajo.getClaveOperacion(), trabajo.getDiagnostico(), trabajo.getActividades(),
                entidades.id(trabajo.getResponsable()), trabajo.getRegistradoEn(), items);
    }
}
