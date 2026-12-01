package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.AuditoriaCambioResponseDto;
import edu.upb.optifacotry.repository.entity.AuditoriaCambio;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AuditoriaCambioRepository;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

@Service
public class AuditoriaCambioService {

    private final AuditoriaCambioRepository repository;
    private final EntidadesJpa entidades;

    public AuditoriaCambioService(AuditoriaCambioRepository repository, EntidadesJpa entidades) {
        this.repository = repository;
        this.entidades = entidades;
    }

    public void agregarAuditoria(String entidad, UUID registroId, String accion, JsonNode anterior,
                                 JsonNode nuevo, String motivo, Usuario usuario) {
        AuditoriaCambio cambio = new AuditoriaCambio();
        cambio.setEntidad(entidad);
        cambio.setRegistroId(registroId);
        cambio.setAccion(accion);
        cambio.setValoresAnteriores(anterior);
        cambio.setValoresNuevos(nuevo);
        cambio.setMotivo(motivo);
        cambio.setUsuario(usuario);
        cambio.setOcurridoEn(Instant.now());
        repository.saveAndFlush(cambio);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN', 'AUDITORIA')")
    @Transactional(readOnly = true)
    public Page<AuditoriaCambioResponseDto> findAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN', 'AUDITORIA')")
    @Transactional(readOnly = true)
    public AuditoriaCambioResponseDto findById(UUID id) {
        return repository.findById(id).map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private AuditoriaCambioResponseDto toResponse(AuditoriaCambio entity) {
        return new AuditoriaCambioResponseDto(
            entity.getId(),
            entity.getEntidad(),
            entity.getRegistroId(),
            entity.getAccion(),
            entity.getValoresAnteriores(),
            entity.getValoresNuevos(),
            entity.getMotivo(),
            entidades.id(entity.getUsuario()),
            entity.getOcurridoEn()
        );
    }
}
