package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import java.util.UUID;

final class RecursosActivos {
    private RecursosActivos() {
    }

    static void verificarLinea(EntityManager entityManager, UUID id) {
        if (id == null) {
            return;
        }
        Linea linea = entityManager.find(Linea.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (linea == null) {
            throw new ResourceNotFoundException(id);
        }
        entityManager.refresh(linea, LockModeType.PESSIMISTIC_WRITE);
        if (Boolean.FALSE.equals(linea.getActivo())) {
            throw new ConflictException("No se puede asignar una línea desactivada.");
        }
    }
}
