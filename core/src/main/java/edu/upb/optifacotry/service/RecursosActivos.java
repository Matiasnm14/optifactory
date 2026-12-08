package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.service.exception.ConflictException;

import java.util.UUID;

final class RecursosActivos {
    private RecursosActivos() {
    }

    static void verificarLinea(EntidadesJpa entidades, UUID id) {
        if (id == null) {
            return;
        }
        Linea linea = entidades.bloquear(Linea.class, id);
        entidades.refrescar(linea);
        verificarLineaActiva(linea);
    }

    static void verificarLineaActiva(Linea linea) {
        if (Boolean.FALSE.equals(linea.getActivo())) {
            throw new ConflictException("No se puede asignar una línea desactivada.");
        }
    }
}
