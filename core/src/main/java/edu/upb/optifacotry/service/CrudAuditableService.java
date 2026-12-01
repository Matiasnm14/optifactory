package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.BaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

public abstract class CrudAuditableService<E extends BaseEntity, Q, R> extends CrudService<E, Q, R> {
    private final AuditoriaCambioService auditoria;
    private final JsonMapper json;
    private final String entidad;

    protected CrudAuditableService(JpaRepository<E, UUID> repository, AuditoriaCambioService auditoria,
                                   JsonMapper json, String entidad) {
        super(repository);
        this.auditoria = auditoria;
        this.json = json;
        this.entidad = entidad;
    }

    @Override
    protected Object capturarAntesDeActualizar(E entity) {
        return toResponse(entity);
    }

    @Override
    protected void despuesDeCrear(E entity, R response, PermisosService.Actor actor) {
        auditoria.agregarAuditoria(entidad, entity.getId(), "CREAR", null,
                json.valueToTree(response), null, actor.usuario());
    }

    @Override
    protected void despuesDeActualizar(E entity, R response, Object anterior, PermisosService.Actor actor) {
        auditoria.agregarAuditoria(entidad, entity.getId(), "ACTUALIZAR", json.valueToTree(anterior),
                json.valueToTree(response), null, actor.usuario());
    }

    @Override
    protected void despuesDeEliminar(UUID id, Object anterior, PermisosService.Actor actor) {
        auditoria.agregarAuditoria(entidad, id, "ELIMINAR", json.valueToTree(anterior),
                null, null, actor.usuario());
    }
}
