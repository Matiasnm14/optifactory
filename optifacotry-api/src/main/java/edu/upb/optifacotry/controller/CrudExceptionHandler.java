package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.service.exception.AsignacionPersonalConflictoException;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InspeccionNoAprobableException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.LineaCompartidaException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;

@RestControllerAdvice
public class CrudExceptionHandler {

    @ExceptionHandler(InspeccionNoAprobableException.class)
    ProblemDetail inspeccionNoAprobable(InspeccionNoAprobableException exception) {
        var problema = conflict(exception);
        problema.setProperty("evaluacion", exception.evaluacion());
        return problema;
    }

    @ExceptionHandler(AsignacionPersonalConflictoException.class)
    ProblemDetail conflictoAsignacion(AsignacionPersonalConflictoException exception) {
        var problema = conflict(exception);
        var evaluacion = exception.evaluacion();
        problema.setProperty("puedeGuardar", evaluacion.puedeGuardar());
        problema.setProperty("bloqueos", evaluacion.bloqueos());
        problema.setProperty("advertencias", evaluacion.advertencias());
        return problema;
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail conflict(ConflictException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(LineaCompartidaException.class)
    ProblemDetail lineaCompartida(LineaCompartidaException exception) {
        var problema = conflict(exception);
        problema.setProperty("codigo", "LINEA_COMPARTIDA_REQUIERE_CONFIRMACION");
        problema.setProperty("lineaId", exception.getLineaId());
        return problema;
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    ProblemDetail forbidden(ForbiddenOperationException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, exception.getMessage());
    }

    @ExceptionHandler(AuthorizationDeniedException.class)
    ProblemDetail methodForbidden() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "La cuenta no tiene permiso para esta operación.");
    }

    @ExceptionHandler(InvalidRequestException.class)
    ProblemDetail invalidRequest(InvalidRequestException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    ProblemDetail notFound(ResourceNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail invalidData(DataIntegrityViolationException exception) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        if (cause instanceof SQLException sqlException && sqlException.getSQLState() != null) {
            return switch (sqlException.getSQLState()) {
                case "23503" -> ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                        "La operación requiere una referencia existente o un registro que no esté en uso.");
                case "23505" -> ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                        "Ya existe un registro con el mismo valor único.");
                default -> ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                        "Uno de los valores no cumple las restricciones de la base de datos.");
            };
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "La operación incumple una restricción de integridad.");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentChange() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "El registro cambió durante la operación.");
    }

    @ExceptionHandler(PropertyReferenceException.class)
    ProblemDetail invalidSort() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "El campo de ordenación no existe.");
    }
}
