package edu.upb.optifacotry.service.exception;

public class LineaCompartidaException extends ConflictException {
    public LineaCompartidaException() {
        super("Ya hay otra orden en producción en esta línea. Confirmá que la máquina que vas a usar esté libre.");
    }
}
