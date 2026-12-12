package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.PlanPreventivoRequestDto;
import edu.upb.optifacotry.repository.dto.response.PlanPreventivoResponseDto;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.PlanPreventivo;
import edu.upb.optifacotry.repository.repos.PlanPreventivoRepository;
import edu.upb.optifacotry.repository.repos.RevisionPreventivaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.Locale;
import java.util.UUID;

@Service
public class PlanPreventivoService {

    private final PlanPreventivoRepository repository;
    private final RevisionPreventivaRepository revisiones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public PlanPreventivoService(PlanPreventivoRepository repository,
                                 RevisionPreventivaRepository revisiones,
                                 PermisosService permisos,
                                 EntidadesJpa entidades) {
        this.repository = repository;
        this.revisiones = revisiones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<PlanPreventivoResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                PlanPreventivoRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public PlanPreventivoResponseDto findById(UUID id) {
        var filtro = PlanPreventivoRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public PlanPreventivoResponseDto create(PlanPreventivoRequestDto request) {
        var actor = permisos.actorActual();
        validar(request);
        PlanPreventivo entidad = new PlanPreventivo();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public PlanPreventivoResponseDto update(UUID id, PlanPreventivoRequestDto request) {
        var actor = permisos.actorActual();
        PlanPreventivo entidad = entidades.bloquear(PlanPreventivo.class, id);
        verificarAreas(entidad, actor.areas());
        validar(request);
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    private void validar(PlanPreventivoRequestDto request) {
        if (request.maquinaId() == null || request.actividades() == null || request.actividades().isBlank()) {
            throw new InvalidRequestException("El plan requiere máquina y actividades.");
        }
        String tipo = request.tipoVencimiento() == null ? "" : request.tipoVencimiento().strip().toUpperCase(Locale.ROOT);
        if ("FECHA".equals(tipo)) {
            if (request.fechaBase() == null || request.frecuenciaTiempo() == null || request.frecuenciaTiempo().isBlank()
                    || request.contador() != null || request.frecuenciaUso() != null || request.lecturaBase() != null) {
                throw new InvalidRequestException("Un plan por fecha requiere fecha base y frecuencia, sin datos de contador.");
            }
            if (!repository.frecuenciaTiempoValida(request.frecuenciaTiempo().strip())) {
                throw new InvalidRequestException("La frecuencia debe ser un intervalo válido y positivo, sin componentes negativos.");
            }
        } else if ("CONTADOR".equals(tipo)) {
            if (request.contador() == null || request.contador().isBlank() || request.frecuenciaUso() == null
                    || request.frecuenciaUso().signum() <= 0 || request.lecturaBase() == null
                    || request.lecturaBase().signum() < 0 || request.frecuenciaTiempo() != null || request.fechaBase() != null) {
                throw new InvalidRequestException("Un plan por contador requiere contador, frecuencia positiva y lectura base no negativa, sin datos de fecha.");
            }
        } else {
            throw new InvalidRequestException("El tipo de vencimiento debe ser FECHA o CONTADOR.");
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        PlanPreventivo entidad = entidades.bloquear(PlanPreventivo.class, id);
        verificarAreas(entidad, actor.areas());
        if (revisiones.existsByPlan_Id(id)) {
            throw new ConflictException("El plan tiene revisiones registradas y conserva su historial.");
        }
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarAreas(PlanPreventivo entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var maquina = entidad.getMaquina();
            var lineaMaquina = maquina == null ? null : maquina.getLinea();
            var areaLineaMaquina = lineaMaquina == null ? null : lineaMaquina.getArea();
            return AmbitoAreas.presentes(entidades.id(areaLineaMaquina));
        });
    }

    private void applyRequest(PlanPreventivoRequestDto request, PlanPreventivo entity) {
        entity.setMaquina(entidades.referencia(Maquina.class, request.maquinaId()));
        entity.setTipoVencimiento(request.tipoVencimiento().strip().toUpperCase(Locale.ROOT));
        entity.setFrecuenciaTiempo(request.frecuenciaTiempo() == null ? null : request.frecuenciaTiempo().strip());
        entity.setContador(request.contador() == null ? null : request.contador().strip());
        entity.setFrecuenciaUso(request.frecuenciaUso());
        entity.setFechaBase(request.fechaBase());
        entity.setLecturaBase(request.lecturaBase());
        entity.setActividades(request.actividades().strip());
        if (request.activo() != null) {
            entity.setActivo(request.activo());
        } else if (entity.getActivo() == null) {
            entity.setActivo(Boolean.TRUE);
        }
    }

    private PlanPreventivoResponseDto toResponse(PlanPreventivo entity) {
        return new PlanPreventivoResponseDto(
            entity.getId(),
            entidades.id(entity.getMaquina()),
            entity.getTipoVencimiento(),
            entity.getFrecuenciaTiempo(),
            entity.getContador(),
            entity.getFrecuenciaUso(),
            entity.getFechaBase(),
            entity.getLecturaBase(),
            entity.getActividades(),
            entity.getActivo()
        );
    }
}
