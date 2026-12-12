package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.DecidirRetornoRequestDto;
import edu.upb.optifacotry.repository.dto.response.DecisionRetornoResponseDto;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.RetornoServicio;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.RetornoServicioRepository;
import edu.upb.optifacotry.repository.repos.SuspensionActividadRepository;
import edu.upb.optifacotry.repository.repos.VerificacionRetornoServicioRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class DecisionRetornoService {
    private final RetornoServicioRepository retornos;
    private final IntervencionRepository intervenciones;
    private final VerificacionRetornoServicioRepository verificaciones;
    private final SuspensionActividadRepository suspensiones;
    private final BloqueoSeguridadArea bloqueoSeguridad;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final DisponibilidadRetornoService disponibilidad;

    public DecisionRetornoService(RetornoServicioRepository retornos, IntervencionRepository intervenciones,
            VerificacionRetornoServicioRepository verificaciones, SuspensionActividadRepository suspensiones,
            BloqueoSeguridadArea bloqueoSeguridad, PermisosService permisos, EntidadesJpa entidades,
            DisponibilidadRetornoService disponibilidad) {
        this.retornos = retornos;
        this.intervenciones = intervenciones;
        this.verificaciones = verificaciones;
        this.suspensiones = suspensiones;
        this.bloqueoSeguridad = bloqueoSeguridad;
        this.permisos = permisos;
        this.entidades = entidades;
        this.disponibilidad = disponibilidad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public DecisionRetornoResponseDto decidir(UUID id, DecidirRetornoRequestDto request) {
        validar(request);
        var actor = permisos.actorActual();
        var filtro = RetornoServicioRepository.visibles(actor.areas());
        RetornoServicio visible = retornos.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
        UUID intervencionId = entidades.id(visible.getIntervencion());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, intervencionId);
        entidades.refrescar(intervencion);
        comprobarVisible(intervencionId, actor.areas());
        RetornoServicio evaluacion = entidades.bloquear(RetornoServicio.class, id);
        // Una segunda petición puede haber leído la evaluación antes de esperar el bloqueo.
        entidades.refrescar(evaluacion);
        if (!Objects.equals(entidades.id(evaluacion.getIntervencion()), intervencionId))
            throw new ConflictException("La intervención de la evaluación cambió durante la operación.");
        if (evaluacion.getRegistradoEn() == null || evaluacion.getMaquina() == null
                || evaluacion.getSinCondicionesPendientes() == null) {
            throw new ConflictException("La evaluación histórica requiere revisión antes de decidir el retorno.");
        }
        String motivo = vacio(request.motivo()) ? null : request.motivo().strip();
        if (evaluacion.getDecision() != null) {
            if (Objects.equals(evaluacion.getDecision(), request.decision()) && Objects.equals(evaluacion.getMotivo(), motivo)
                    && Objects.equals(evaluacion.getRestriccionesRevisadas(), request.restriccionesRevisadas())) {
                return respuesta(evaluacion);
            }
            throw new ConflictException("La evaluación ya tiene una decisión y su historial no puede modificarse.");
        }
        var ultima = retornos.findFirstByIntervencion_IdAndRegistradoEnIsNotNullOrderByOrdenEvaluacionDesc(intervencionId)
                .orElseThrow(() -> new ConflictException("No existe una evaluación vigente."));
        if (!ultima.getId().equals(id)) throw new ConflictException("La evaluación fue reemplazada por otra más reciente.");
        if (!"COMPLETADA".equals(intervencion.getEstado())
                || !Objects.equals(entidades.id(intervencion.getMaquina()), entidades.id(evaluacion.getMaquina()))) {
            throw new ConflictException("La intervención debe seguir completada y vinculada a la misma máquina.");
        }
        var items = verificaciones.findByRetorno_IdOrderById(id);
        if (items.isEmpty()) throw new ConflictException("La evaluación no tiene comprobaciones registradas.");
        UUID maquinaId = entidades.id(evaluacion.getMaquina());
        Maquina maquina = entidades.bloquear(Maquina.class, maquinaId);
        entidades.refrescar(maquina);
        comprobarVisible(intervencionId, actor.areas());
        if ("APROBADA".equals(request.decision())) {
            if (!Boolean.TRUE.equals(evaluacion.getSinCondicionesPendientes()) || items.stream().anyMatch(v ->
                    !"CONFORME".equals(v.getResultado()) && !("NO_APLICA".equals(v.getResultado()) && !vacio(v.getJustificacion())))) {
                throw new ConflictException("No se puede aprobar con comprobaciones no conformes o condiciones pendientes.");
            }
            UUID lineaId = entidades.id(maquina.getLinea());
            if (lineaId == null) throw new ConflictException("La máquina necesita una línea y área para revisar restricciones.");
            Linea linea = entidades.bloquear(Linea.class, lineaId);
            entidades.refrescar(linea);
            UUID areaId = entidades.id(linea.getArea());
            if (areaId == null) throw new ConflictException("La línea necesita un área para revisar restricciones.");
            comprobarVisible(intervencionId, actor.areas());
            bloqueoSeguridad.bloquear(areaId);
            if (suspensiones.existeSuspensionParaLinea(areaId, lineaId)) {
                throw new ConflictException("Existe una suspensión de seguridad vigente para la máquina o su línea.");
            }
        }
        evaluacion.setDecision(request.decision());
        evaluacion.setMotivo(motivo);
        evaluacion.setRestriccionesRevisadas(request.restriccionesRevisadas());
        Usuario responsable = entidades.referencia(Usuario.class, actor.usuarioId());
        Instant fecha = Instant.now().truncatedTo(ChronoUnit.MICROS);
        evaluacion.setResponsable(responsable);
        evaluacion.setDecididoEn(fecha);
        retornos.flush();
        disponibilidad.registrar(evaluacion, "APROBADA".equals(request.decision()) ? "RETORNO_APROBADO" : "RETORNO_RECHAZADO", responsable, fecha);
        return respuesta(evaluacion);
    }

    private void validar(DecidirRetornoRequestDto request) {
        if (!Set.of("APROBADA", "RECHAZADA").contains(request.decision()))
            throw new InvalidRequestException("La decisión debe ser APROBADA o RECHAZADA.");
        if ("RECHAZADA".equals(request.decision()) && vacio(request.motivo()))
            throw new InvalidRequestException("El rechazo requiere un motivo.");
        if ("APROBADA".equals(request.decision()) && !Boolean.TRUE.equals(request.restriccionesRevisadas()))
            throw new InvalidRequestException("Debe confirmar la revisión de las restricciones para aprobar.");
    }

    private void comprobarVisible(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas).and((r, q, c) -> c.equal(r.get("id"), id))))
            throw new ResourceNotFoundException(id);
    }

    private static boolean vacio(String valor) { return valor == null || valor.isBlank(); }

    private DecisionRetornoResponseDto respuesta(RetornoServicio r) {
        return new DecisionRetornoResponseDto(r.getId(), entidades.id(r.getIntervencion()), entidades.id(r.getMaquina()),
                r.getDecision(), r.getMotivo(), r.getRestriccionesRevisadas(), entidades.id(r.getResponsable()), r.getDecididoEn());
    }
}
