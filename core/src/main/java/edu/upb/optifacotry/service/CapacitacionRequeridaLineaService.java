package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CapacitacionRequeridaLineaRequestDto;
import edu.upb.optifacotry.repository.dto.request.RequisitosPersonalRequestDto;
import edu.upb.optifacotry.repository.dto.response.CapacitacionRequeridaLineaResponseDto;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto;
import edu.upb.optifacotry.repository.entity.Capacitacion;
import edu.upb.optifacotry.repository.entity.CapacitacionRequeridaLinea;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.repos.CapacitacionRepository;
import edu.upb.optifacotry.repository.repos.CapacitacionRequeridaLineaRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class CapacitacionRequeridaLineaService {

    private final CapacitacionRequeridaLineaRepository repository;
    private final CapacitacionRepository capacitaciones;
    private final LineaRepository lineas;
    private final OperacionOrdenRepository operaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public CapacitacionRequeridaLineaService(CapacitacionRequeridaLineaRepository repository,
                                            CapacitacionRepository capacitaciones, LineaRepository lineas,
                                            OperacionOrdenRepository operaciones, PermisosService permisos,
                                            EntidadesJpa entidades) {
        this.repository = repository;
        this.capacitaciones = capacitaciones;
        this.lineas = lineas;
        this.operaciones = operaciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RequisitosPersonalResponseDto consultarPorLinea(UUID lineaId) {
        var filtro = LineaRepository.visibles(permisos.actorActual().areas());
        var linea = lineas.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), lineaId)))
                .orElseThrow(() -> new ResourceNotFoundException(lineaId));
        return requisitos(linea, null);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RequisitosPersonalResponseDto consultarPorOperacion(UUID operacionId) {
        var filtro = OperacionOrdenRepository.visibles(permisos.actorActual().areas());
        var operacion = operaciones.findOne(filtro.and(
                        (raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), operacionId)))
                .orElseThrow(() -> new ResourceNotFoundException(operacionId));
        return requisitos(operacion.getOrden().getLinea(), operacionId);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL')")
    @Transactional
    public RequisitosPersonalResponseDto actualizarPorLinea(UUID lineaId, RequisitosPersonalRequestDto request) {
        var linea = bloquearLinea(lineaId, permisos.actorActual().areas());
        var cantidades = new TreeMap<UUID, Integer>();
        for (var requisito : request.capacitaciones()) {
            if (cantidades.putIfAbsent(requisito.capacitacionId(), requisito.cantidadPersonas()) != null) {
                throw new InvalidRequestException("Una capacitación solo puede aparecer una vez en los requisitos.");
            }
        }

        var capacitacionesActivas = new HashMap<UUID, Capacitacion>();
        for (UUID capacitacionId : cantidades.keySet()) {
            capacitacionesActivas.put(capacitacionId, capacitacionActiva(capacitacionId));
        }

        Map<UUID, CapacitacionRequeridaLinea> conservados = new HashMap<>();
        for (var requisito : repository.findByLinea_IdOrderByIdAsc(lineaId)) {
            UUID capacitacionId = entidades.id(requisito.getCapacitacion());
            if (capacitacionId == null || !cantidades.containsKey(capacitacionId)
                    || conservados.putIfAbsent(capacitacionId, requisito) != null) {
                repository.delete(requisito);
            }
        }
        for (var requerido : cantidades.entrySet()) {
            UUID capacitacionId = requerido.getKey();
            var requisito = conservados.get(capacitacionId);
            if (requisito == null) {
                requisito = new CapacitacionRequeridaLinea();
                requisito.setLinea(linea);
                requisito.setCapacitacion(capacitacionesActivas.get(capacitacionId));
            }
            requisito.setCantidadPersonas(requerido.getValue());
            repository.save(requisito);
        }
        linea.setDotacionMinima(request.dotacionMinima());
        repository.flush();
        return requisitos(linea, null);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<CapacitacionRequeridaLineaResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                CapacitacionRequeridaLineaRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public CapacitacionRequeridaLineaResponseDto findById(UUID id) {
        var filtro = CapacitacionRequeridaLineaRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL')")
    @Transactional
    public CapacitacionRequeridaLineaResponseDto create(CapacitacionRequeridaLineaRequestDto request) {
        var linea = bloquearLinea(request.lineaId(), permisos.actorActual().areas());
        CapacitacionRequeridaLinea entidad = new CapacitacionRequeridaLinea();
        applyRequest(request, entidad, linea);
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL')")
    @Transactional
    public CapacitacionRequeridaLineaResponseDto update(UUID id, CapacitacionRequeridaLineaRequestDto request) {
        var lineaId = lineaDelRequisito(id);
        var linea = bloquearCambioLinea(lineaId, request.lineaId(), permisos.actorActual().areas());
        var entidad = bloquearRequisito(id, lineaId);
        applyRequest(request, entidad, linea);
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('PERSONAL')")
    @Transactional
    public void delete(UUID id) {
        var lineaId = lineaDelRequisito(id);
        bloquearLinea(lineaId, permisos.actorActual().areas());
        var entidad = bloquearRequisito(id, lineaId);
        repository.delete(entidad);
        repository.flush();
    }

    private RequisitosPersonalResponseDto requisitos(Linea linea, UUID operacionId) {
        var cantidades = new TreeMap<UUID, Integer>();
        for (var requisito : repository.findByLinea_IdOrderByIdAsc(linea.getId())) {
            UUID capacitacionId = entidades.id(requisito.getCapacitacion());
            Integer cantidad = requisito.getCantidadPersonas();
            if (capacitacionId == null || cantidad == null || cantidad <= 0
                    || cantidades.putIfAbsent(capacitacionId, cantidad) != null) {
                throw new ConflictException("La línea tiene requisitos inconsistentes. Actualice los requisitos de personal.");
            }
        }
        if (linea.getDotacionMinima() != null && linea.getDotacionMinima() < 0) {
            throw new ConflictException("La línea tiene una dotación mínima inválida.");
        }
        var requisitos = cantidades.entrySet().stream()
                .map(entrada -> new RequisitosPersonalResponseDto.CapacitacionRequerida(
                        entrada.getKey(), entrada.getValue()))
                .toList();
        return new RequisitosPersonalResponseDto(linea.getId(), operacionId, linea.getDotacionMinima(), requisitos);
    }

    private Linea bloquearLinea(UUID lineaId, Set<UUID> areas) {
        var linea = entidades.bloquear(Linea.class, lineaId);
        AmbitoAreas.verificar(areas, () -> AmbitoAreas.presentes(entidades.id(linea.getArea())));
        return linea;
    }

    private Linea bloquearCambioLinea(UUID actual, UUID destino, Set<UUID> areas) {
        // Las escrituras que tocan dos líneas las bloquean en el mismo orden.
        int orden = actual.compareTo(destino);
        if (orden < 0) {
            bloquearLinea(actual, areas);
        }
        var nuevaLinea = bloquearLinea(destino, areas);
        if (orden > 0) {
            bloquearLinea(actual, areas);
        }
        return nuevaLinea;
    }

    private UUID lineaDelRequisito(UUID id) {
        return repository.findLineaId(id).orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private CapacitacionRequeridaLinea bloquearRequisito(UUID id, UUID lineaId) {
        var requisito = entidades.bloquear(CapacitacionRequeridaLinea.class, id);
        if (!lineaId.equals(entidades.id(requisito.getLinea()))) {
            throw new ConflictException("El requisito cambió de línea. Vuelva a consultar el requisito.");
        }
        return requisito;
    }

    private Capacitacion capacitacionActiva(UUID id) {
        var capacitacion = capacitaciones.findLockedById(id).orElseThrow(() -> new ResourceNotFoundException(id));
        if (!Boolean.TRUE.equals(capacitacion.getActivo())) {
            throw new InvalidRequestException("La capacitación requerida debe estar activa.");
        }
        return capacitacion;
    }

    private void applyRequest(CapacitacionRequeridaLineaRequestDto request, CapacitacionRequeridaLinea entity,
                              Linea linea) {
        var capacitacion = capacitacionActiva(request.capacitacionId());
        boolean duplicado = repository.findByLinea_IdOrderByIdAsc(linea.getId()).stream()
                .anyMatch(otro -> !otro.getId().equals(entity.getId())
                        && request.capacitacionId().equals(entidades.id(otro.getCapacitacion())));
        if (duplicado) {
            throw new ConflictException("La capacitación ya es un requisito de esta línea.");
        }
        entity.setLinea(linea);
        entity.setCapacitacion(capacitacion);
        entity.setCantidadPersonas(request.cantidadPersonas());
    }

    private CapacitacionRequeridaLineaResponseDto toResponse(CapacitacionRequeridaLinea entity) {
        return new CapacitacionRequeridaLineaResponseDto(
            entity.getId(),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getCapacitacion()),
            entity.getCantidadPersonas()
        );
    }
}
