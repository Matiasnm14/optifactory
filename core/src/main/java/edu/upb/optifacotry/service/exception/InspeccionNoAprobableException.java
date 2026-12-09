package edu.upb.optifacotry.service.exception;

import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto;

public class InspeccionNoAprobableException extends ConflictException {

    private final EvaluacionInspeccionResponseDto evaluacion;

    public InspeccionNoAprobableException(EvaluacionInspeccionResponseDto evaluacion) {
        super(evaluacion.bloqueos().isEmpty() ? "La inspección tiene muestras o controles pendientes, o mediciones con desviaciones."
                : evaluacion.bloqueos().getFirst().detalle());
        this.evaluacion = evaluacion;
    }

    public EvaluacionInspeccionResponseDto evaluacion() {
        return evaluacion;
    }
}
