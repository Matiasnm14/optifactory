package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.AprobarAlternativaRequestDto;
import edu.upb.optifacotry.repository.dto.response.DecisionAlternativaResponseDto;
import edu.upb.optifacotry.repository.entity.Alternativa;
import edu.upb.optifacotry.repository.entity.EvaluacionInterrupcion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AlternativaRepository;
import edu.upb.optifacotry.repository.repos.EvaluacionInterrupcionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

@Service
public class DecisionAlternativaService {
    private final EvaluacionInterrupcionRepository evaluaciones;
    private final AlternativaRepository alternativas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DecisionAlternativaService(EvaluacionInterrupcionRepository evaluaciones,
                                      AlternativaRepository alternativas, PermisosService permisos,
                                      EntidadesJpa entidades) {
        this.evaluaciones = evaluaciones;
        this.alternativas = alternativas;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Optional<DecisionAlternativaResponseDto> consultar(UUID id) {
        var evaluacion = evaluaciones.findOne(visible(id)).orElseThrow(() -> new ResourceNotFoundException(id));
        return Optional.ofNullable(decisionDe(evaluacion));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public DecisionAlternativaResponseDto aprobar(UUID id, AprobarAlternativaRequestDto datos) {
        String justificacion = datos.justificacion().strip();
        if (justificacion.isBlank() || justificacion.indexOf(0) >= 0) {
            throw new InvalidRequestException("Indica una justificación válida para aprobar la alternativa.");
        }
        var filtro = visible(id);
        if (!evaluaciones.exists(filtro)) {
            throw new ResourceNotFoundException(id);
        }
        // La fila de evaluación serializa aprobaciones concurrentes y conserva al primer responsable.
        var evaluacion = entidades.bloquear(EvaluacionInterrupcion.class, id);
        if (!evaluaciones.exists(filtro)) {
            throw new ResourceNotFoundException(id);
        }
        var anterior = decisionDe(evaluacion);
        if (anterior != null && anterior.alternativaId().equals(datos.alternativaId())
                && anterior.justificacion().equals(justificacion)) {
            return anterior;
        }
        if (tieneDatosDeDecision(evaluacion)) {
            throw new ConflictException("Esta evaluación ya tiene una decisión registrada.");
        }
        if (evaluacion.getOrden() == null || evaluacion.getEvaluadaEn() == null) {
            throw new ConflictException("La decisión requiere una evaluación registrada para una orden.");
        }
        if (!alternativas.existsByIdAndEvaluacion_Id(datos.alternativaId(), id)) {
            throw new ResourceNotFoundException(datos.alternativaId());
        }

        evaluacion.setAlternativaElegida(entidades.referencia(Alternativa.class, datos.alternativaId()));
        evaluacion.setJustificacion(justificacion);
        evaluacion.setAprobadoPor(entidades.referencia(Usuario.class, permisos.actorActual().usuarioId()));
        evaluacion.setAprobadoEn(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        return decisionDe(evaluacion);
    }

    DecisionAlternativaResponseDto decisionDe(EvaluacionInterrupcion evaluacion) {
        if (evaluacion.getAlternativaElegida() == null || evaluacion.getOrden() == null
                || evaluacion.getJustificacion() == null || evaluacion.getJustificacion().isBlank()
                || evaluacion.getAprobadoPor() == null || evaluacion.getAprobadoEn() == null) {
            return null;
        }
        if (!evaluacion.getId().equals(entidades.id(evaluacion.getAlternativaElegida().getEvaluacion()))) {
            return null;
        }
        return new DecisionAlternativaResponseDto(evaluacion.getId(), entidades.id(evaluacion.getOrden()),
                entidades.id(evaluacion.getAlternativaElegida()), evaluacion.getJustificacion(),
                entidades.id(evaluacion.getAprobadoPor()), evaluacion.getAprobadoPor().getNombre(), evaluacion.getAprobadoEn());
    }

    private boolean tieneDatosDeDecision(EvaluacionInterrupcion evaluacion) {
        return evaluacion.getAlternativaElegida() != null || evaluacion.getJustificacion() != null
                || evaluacion.getAprobadoPor() != null || evaluacion.getAprobadoEn() != null;
    }

    private Specification<EvaluacionInterrupcion> visible(UUID id) {
        return EvaluacionInterrupcionRepository.visibles(permisos.actorActual().areas())
                .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id));
    }
}
