package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.EstadoManualLineaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EstadoOperativoResponseDto;
import edu.upb.optifacotry.repository.entity.EstadoOperativo;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.EstadoOperativoRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class RegistroEstadoLineaService {
    private final EntidadesJpa entidades;
    private final PermisosService permisos;
    private final EstadoOperativoRepository estados;

    public RegistroEstadoLineaService(EntidadesJpa entidades, PermisosService permisos, EstadoOperativoRepository estados) {
        this.entidades = entidades;
        this.permisos = permisos;
        this.estados = estados;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public EstadoOperativoResponseDto registrar(UUID id, EstadoManualLineaRequestDto request) {
        var actor = permisos.actorActual();
        Linea linea = entidades.bloquear(Linea.class, id);
        if (linea.getArea() == null || !actor.areas().contains(linea.getArea().getId())) {
            throw new ResourceNotFoundException(id);
        }
        if (!Boolean.TRUE.equals(linea.getActivo())) {
            throw new ConflictException("La línea está inactiva; no se puede registrar una observación nueva.");
        }
        Instant ahora = Instant.now();
        var estado = new EstadoOperativo();
        estado.setLinea(linea);
        estado.setEstado(request.estado().name());
        estado.setTipoFuente("MANUAL");
        estado.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        estado.setOrigenEn(ahora);
        estado.setRecibidoEn(ahora);
        estados.saveAndFlush(estado);
        return new EstadoOperativoResponseDto(estado.getId(), id, null, estado.getEstado(), "MANUAL",
                null, actor.usuarioId(), ahora, ahora);
    }
}
