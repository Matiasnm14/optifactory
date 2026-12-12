package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RegistrarEvaluacionRetornoRequestDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionRetornoResponseDto;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.RetornoServicio;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VerificacionRetornoServicio;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.RetornoServicioRepository;
import edu.upb.optifacotry.repository.repos.TrabajoIntervencionRepository;
import edu.upb.optifacotry.repository.repos.VerificacionRetornoServicioRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class EvaluacionRetornoService {
    private static final Set<String> RESULTADOS = Set.of("CONFORME", "NO_CONFORME", "NO_APLICA");
    private final IntervencionRepository intervenciones;
    private final TrabajoIntervencionRepository trabajos;
    private final RetornoServicioRepository retornos;
    private final VerificacionRetornoServicioRepository verificaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final DisponibilidadRetornoService disponibilidad;

    public EvaluacionRetornoService(IntervencionRepository intervenciones, TrabajoIntervencionRepository trabajos,
            RetornoServicioRepository retornos, VerificacionRetornoServicioRepository verificaciones,
            PermisosService permisos, EntidadesJpa entidades, DisponibilidadRetornoService disponibilidad) {
        this.intervenciones = intervenciones;
        this.trabajos = trabajos;
        this.retornos = retornos;
        this.verificaciones = verificaciones;
        this.permisos = permisos;
        this.entidades = entidades;
        this.disponibilidad = disponibilidad;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public EvaluacionRetornoResponseDto registrar(RegistrarEvaluacionRetornoRequestDto request) {
        var actor = permisos.actorActual();
        validarDatos(request);
        comprobarVisible(request.intervencionId(), actor.areas());
        Intervencion intervencion = entidades.bloquear(Intervencion.class, request.intervencionId());
        comprobarVisible(request.intervencionId(), actor.areas());
        if (!request.maquinaId().equals(entidades.id(intervencion.getMaquina()))) {
            throw new InvalidRequestException("La máquina debe corresponder a la intervención.");
        }
        if (!"COMPLETADA".equals(intervencion.getEstado()) || vacio(intervencion.getVerificacion())
                || vacio(intervencion.getResultado()) || !trabajos.existsByIntervencion_Id(intervencion.getId())) {
            throw new ConflictException("La intervención debe estar completada con trabajo, verificación y resultado.");
        }
        Maquina maquina = entidades.bloquear(Maquina.class, request.maquinaId());
        entidades.refrescar(maquina);
        comprobarVisible(request.intervencionId(), actor.areas());
        Instant fecha = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Usuario usuario = entidades.referencia(Usuario.class, actor.usuarioId());
        RetornoServicio evaluacion = new RetornoServicio();
        evaluacion.setIntervencion(intervencion);
        evaluacion.setMaquina(maquina);
        evaluacion.setRegistradoPor(usuario);
        evaluacion.setRegistradoEn(fecha);
        evaluacion.setSinCondicionesPendientes(request.sinCondicionesPendientes());
        evaluacion.setCondicionesPendientes(vacio(request.condicionesPendientes()) ? null : request.condicionesPendientes().strip());
        retornos.saveAndFlush(evaluacion);
        var items = request.verificaciones().stream().map(v -> {
            var item = new VerificacionRetornoServicio();
            item.setRetorno(evaluacion);
            item.setDescripcion(v.descripcion().strip());
            item.setResultado(v.resultado());
            item.setJustificacion(vacio(v.justificacion()) ? null : v.justificacion().strip());
            item.setRegistradoPor(usuario);
            item.setRegistradoEn(fecha);
            return item;
        }).toList();
        verificaciones.saveAllAndFlush(items);
        disponibilidad.registrar(evaluacion, "EVALUACION_REGISTRADA", usuario, fecha);
        return respuesta(evaluacion, items);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public EvaluacionRetornoResponseDto obtener(UUID id) {
        var filtro = RetornoServicioRepository.visibles(permisos.actorActual().areas());
        RetornoServicio evaluacion = retornos.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
        if (evaluacion.getRegistradoEn() == null) throw new ResourceNotFoundException(id);
        return respuesta(evaluacion, verificaciones.findByRetorno_IdOrderById(id));
    }

    private void validarDatos(RegistrarEvaluacionRetornoRequestDto request) {
        if (Boolean.TRUE.equals(request.sinCondicionesPendientes()) != vacio(request.condicionesPendientes())) {
            throw new InvalidRequestException("Indique si existen condiciones pendientes y descríbalas cuando corresponda.");
        }
        for (var v : request.verificaciones()) {
            if (!RESULTADOS.contains(v.resultado())) {
                throw new InvalidRequestException("El resultado debe ser CONFORME, NO_CONFORME o NO_APLICA.");
            }
            if ("NO_APLICA".equals(v.resultado()) && vacio(v.justificacion())) {
                throw new InvalidRequestException("Una verificación no aplicable requiere justificación.");
            }
        }
    }

    private void comprobarVisible(UUID id, Set<UUID> areas) {
        if (!intervenciones.exists(IntervencionRepository.visibles(areas).and((r, q, c) -> c.equal(r.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }

    private static boolean vacio(String valor) { return valor == null || valor.isBlank(); }

    private EvaluacionRetornoResponseDto respuesta(RetornoServicio r, List<VerificacionRetornoServicio> items) {
        return new EvaluacionRetornoResponseDto(r.getId(), entidades.id(r.getMaquina()), entidades.id(r.getIntervencion()),
                r.getSinCondicionesPendientes(), r.getCondicionesPendientes(), entidades.id(r.getRegistradoPor()),
                r.getRegistradoEn(), items.stream().map(v -> new EvaluacionRetornoResponseDto.Verificacion(v.getId(),
                        v.getDescripcion(), v.getResultado(), v.getJustificacion(), entidades.id(v.getRegistradoPor()),
                        v.getRegistradoEn())).toList(), r.getDecision(), r.getMotivo(), r.getRestriccionesRevisadas(),
                entidades.id(r.getResponsable()), r.getDecididoEn());
    }
}
