package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.BaseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static edu.upb.optifacotry.service.AccionPermiso.CREAR;
import static edu.upb.optifacotry.service.AccionPermiso.ELIMINAR;
import static edu.upb.optifacotry.service.AccionPermiso.MODIFICAR;

public abstract class CrudService<E extends BaseEntity, Q, R> extends ReadOnlyCrudService<E, R> {

    protected CrudService(JpaRepository<E, UUID> repository) {
        super(repository);
    }

    @Transactional
    public R create(Q request) {
        PermisosService.Actor actor = actorActual();
        AlcancePermiso permiso = acceso(CREAR, actor);
        E entity = newEntity();
        prepararEscritura(request, entity, permiso, actor);
        E saved = repository.saveAndFlush(entity);
        entityManager.refresh(saved);
        R response = toResponse(saved);
        despuesDeCrear(saved, response, actor);
        return response;
    }

    @Transactional
    public R update(UUID id, Q request) {
        PermisosService.Actor actor = actorActual();
        AlcancePermiso permiso = acceso(MODIFICAR, actor);
        E entity = findEntityForUpdate(id);
        permiso.verificar(entity);
        Object anterior = capturarAntesDeActualizar(entity);
        prepararEscritura(request, entity, permiso, actor);
        repository.flush();
        entityManager.refresh(entity);
        R response = toResponse(entity);
        despuesDeActualizar(entity, response, anterior, actor);
        return response;
    }

    @Transactional
    public void delete(UUID id) {
        PermisosService.Actor actor = actorActual();
        AlcancePermiso permiso = acceso(ELIMINAR, actor);
        E entity = findEntityForUpdate(id);
        permiso.verificar(entity);
        Object anterior = capturarAntesDeActualizar(entity);
        repository.delete(entity);
        repository.flush();
        despuesDeEliminar(id, anterior, actor);
    }

    protected abstract E newEntity();

    protected abstract void applyRequest(Q request, E entity);

    // Las validaciones sobre otras entidades pueden ejecutarse una vez autorizado el alcance.
    protected void completarEscritura(Q request, E entity, PermisosService.Actor actor) {
    }

    protected Object capturarAntesDeActualizar(E entity) {
        return null;
    }

    protected void despuesDeCrear(E entity, R response, PermisosService.Actor actor) {
    }

    protected void despuesDeActualizar(E entity, R response, Object anterior, PermisosService.Actor actor) {
    }

    protected void despuesDeEliminar(UUID id, Object anterior, PermisosService.Actor actor) {
    }

    private void prepararEscritura(Q request, E entity, AlcancePermiso permiso, PermisosService.Actor actor) {
        applyRequest(request, entity);
        permiso.verificar(entity);
        completarEscritura(request, entity, actor);
    }
}
