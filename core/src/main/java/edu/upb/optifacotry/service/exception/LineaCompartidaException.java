package edu.upb.optifacotry.service.exception;

import java.util.UUID;

public class LineaCompartidaException extends ConflictException {
    private final UUID lineaId;

    public LineaCompartidaException(UUID lineaId, String mensaje) {
        super(mensaje);
        this.lineaId = lineaId;
    }

    public UUID getLineaId() {
        return lineaId;
    }
}
