package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.PrevisionReparacionResponseDto;
import edu.upb.optifacotry.repository.entity.EstimacionReparacion;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.repos.EstimacionReparacionRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PrevisionReparacionService {
    private final IntervencionRepository intervenciones;
    private final EstimacionReparacionRepository estimaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public PrevisionReparacionService(IntervencionRepository intervenciones, EstimacionReparacionRepository estimaciones,
            PermisosService permisos, EntidadesJpa entidades) {
        this.intervenciones = intervenciones;
        this.estimaciones = estimaciones;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<PrevisionReparacionResponseDto> listar(Pageable pageable) {
        Pageable ordenado = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("id"));
        var pagina = intervenciones.findAll(IntervencionRepository.visibles(permisos.actorActual().areas()), ordenado);
        List<UUID> ids = pagina.getContent().stream().map(Intervencion::getId).toList();
        Map<UUID, EstimacionReparacion> ultimas = ids.isEmpty() ? Map.of()
                : estimaciones.ultimasPorIntervencion(ids).stream()
                .collect(Collectors.toMap(e -> entidades.id(e.getIntervencion()), e -> e));
        return pagina.map(i -> {
            var maquina = i.getMaquina();
            var estimacion = ultimas.get(i.getId());
            String situacion = estimacion == null ? "SIN_ESTIMACION"
                    : estimacion.getFinalizacionEstimada() == null ? "DATOS_INCOMPLETOS" : "PREVISTA";
            return new PrevisionReparacionResponseDto(i.getId(), entidades.id(maquina),
                    maquina == null ? null : maquina.getCodigo(), maquina == null ? null : maquina.getNombre(),
                    i.getEstado(), situacion, estimacion == null ? null : estimacion.getFinalizacionEstimada());
        });
    }
}
