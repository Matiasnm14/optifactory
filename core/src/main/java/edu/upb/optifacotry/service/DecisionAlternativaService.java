package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.AprobarAlternativaRequestDto;
import edu.upb.optifacotry.repository.dto.response.DecisionAlternativaResponseDto;
import edu.upb.optifacotry.repository.entity.Alternativa;
import edu.upb.optifacotry.repository.entity.EvaluacionInterrupcion;
import edu.upb.optifacotry.repository.entity.Usuario;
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
    private final AlternativasGuardadas guardadas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DecisionAlternativaService(EvaluacionInterrupcionRepository evaluaciones,
                                      AlternativasGuardadas guardadas, PermisosService permisos,
                                      EntidadesJpa entidades) {
        this.evaluaciones = evaluaciones;
        this.guardadas = guardadas;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Optional<DecisionAlternativaResponseDto> consultar(UUID id) {
        var evaluacion = evaluaciones.findOne(visible(id)).orElseThrow(() -> new ResourceNotFoundException(id));
        return Optional.ofNullable(decisionConsultable(evaluacion));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public DecisionAlternativaResponseDto aprobar(UUID id, AprobarAlternativaRequestDto datos) {
        String justificacion = datos.justificacion().strip();
        if (!tieneContenidoVisible(justificacion)) {
            throw new InvalidRequestException("Indica una justificación con contenido visible para aprobar la alternativa.");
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
        var anterior = decisionConsultable(evaluacion);
        if (anterior != null && anterior.alternativaId().equals(datos.alternativaId())
                && anterior.justificacion().equals(justificacion)) {
            return anterior;
        }
        if (anterior != null) {
            throw new ConflictException("Esta evaluación ya tiene una decisión registrada.");
        }
        var comparacion = guardadas.recuperar(evaluacion).orElseThrow(() -> new ConflictException(
                "La evaluación no tiene una comparación completa. No se pueden recuperar todas sus alternativas y supuestos."));
        if (comparacion.opciones().stream().noneMatch(opcion -> opcion.id().equals(datos.alternativaId()))) {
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
                || !tieneContenidoVisible(evaluacion.getJustificacion())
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

    private DecisionAlternativaResponseDto decisionConsultable(EvaluacionInterrupcion evaluacion) {
        var decision = decisionDe(evaluacion);
        if (decision == null && tieneDatosDeDecision(evaluacion)) {
            throw new ConflictException("La decisión registrada está incompleta o es inconsistente. Revisa sus datos históricos.");
        }
        return decision;
    }

    private boolean tieneContenidoVisible(String texto) {
        return texto != null && texto.indexOf(0) < 0 && texto.codePoints().anyMatch(this::esVisible);
    }

    private boolean esVisible(int codigo) {
        if (Character.isWhitespace(codigo) || Character.isSpaceChar(codigo)) return false;
        return switch (Character.getType(codigo)) {
            case Character.CONTROL, Character.FORMAT, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK,
                 Character.COMBINING_SPACING_MARK, Character.UNASSIGNED, Character.SURROGATE -> false;
            default -> switch (codigo) {
                // Los rellenos de hangul y la celda vacía de braille se clasifican como letras o símbolos.
                case 0x115F, 0x1160, 0x2800, 0x3164, 0xFFA0 -> false;
                default -> true;
            };
        };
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
