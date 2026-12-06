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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

@Service
public class AuditoriaCambioService {

    private final AuditoriaCambioRepository repository;
    private final EntidadesJpa entidades;
    private final PermisosService permisos;
    private final JsonMapper json;

    public AuditoriaCambioService(AuditoriaCambioRepository repository, EntidadesJpa entidades,
                                  PermisosService permisos, JsonMapper json) {
        this.repository = repository;
        this.entidades = entidades;
        this.permisos = permisos;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void auditarCambioDeCatalogo(String entidad, UUID id, String accion, Object anterior, Object nuevo) {
        Usuario actor = entidades.referencia(Usuario.class, permisos.actorActual().usuarioId());
        agregarAuditoria(entidad, id, accion,
                anterior == null ? null : json.valueToTree(anterior),
                nuevo == null ? null : json.valueToTree(nuevo), null, actor);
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
