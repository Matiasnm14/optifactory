package edu.upb.optifacotry.service.exception;

import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto;

public class AsignacionPersonalConflictoException extends ConflictException {

    private final ConflictosAsignacionPersonalResponseDto evaluacion;

    public AsignacionPersonalConflictoException(ConflictosAsignacionPersonalResponseDto evaluacion) {
        super("La asignación tiene conflictos que impiden guardarla.");
        this.evaluacion = evaluacion;
    }

    public ConflictosAsignacionPersonalResponseDto evaluacion() {
        return evaluacion;
    }
}
