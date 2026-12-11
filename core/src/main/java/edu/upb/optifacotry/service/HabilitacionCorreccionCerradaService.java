package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.HabilitacionCorreccionCerradaRequestDto;
import edu.upb.optifacotry.repository.dto.response.HabilitacionCorreccionCerradaResponseDto;
import edu.upb.optifacotry.repository.entity.HabilitacionCorreccionCerrada;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.HabilitacionCorreccionCerradaRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRolRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class HabilitacionCorreccionCerradaService {

    private static final String ENTIDAD = "habilitaciones_correccion_cerrada";
    private final HabilitacionCorreccionCerradaRepository habilitaciones;
    private final AreaRepository areas;
    private final UsuarioRepository usuarios;
    private final UsuarioRolRepository roles;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;

    public HabilitacionCorreccionCerradaService(HabilitacionCorreccionCerradaRepository habilitaciones,
                                                AreaRepository areas, UsuarioRepository usuarios, UsuarioRolRepository roles,
                                                PermisosService permisos, EntidadesJpa entidades,
                                                AuditoriaCambioService auditoria) {
        this.habilitaciones = habilitaciones;
        this.areas = areas;
        this.usuarios = usuarios;
        this.roles = roles;
        this.permisos = permisos;
        this.entidades = entidades;
        this.auditoria = auditoria;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN')")
    @Transactional(readOnly = true)
    public Page<HabilitacionCorreccionCerradaResponseDto> listar(Pageable pageable) {
        return habilitaciones.findAll(pageable).map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN')")
    @Transactional
    public HabilitacionCorreccionCerradaResponseDto otorgar(HabilitacionCorreccionCerradaRequestDto solicitud) {
        UUID administrador = requerirAdministradorVigente();
        // Los bloqueos compartidos de ambas cuentas son compatibles incluso en asignaciones cruzadas.
        var usuario = usuarios.findForAuthorizationById(solicitud.usuarioId())
                .orElseThrow(() -> new ResourceNotFoundException(solicitud.usuarioId()));
        entidades.refrescar(usuario);
        UUID areaId = solicitud.areaId();
        if (!areas.existsById(areaId)) {
            throw new ResourceNotFoundException(areaId);
        }
        Instant ahora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!Boolean.TRUE.equals(usuario.getActivo()) || !PermisosService.areasAsignadas(usuario).contains(areaId)
                || !roles.findCodigosVigentes(usuario.getId(), ahora).contains("SUPERVISION_PRODUCCION")) {
            throw new ConflictException("El usuario debe ser supervisor activo con acceso al área.");
        }
        if (habilitaciones.findByUsuarioIdAndAreaIdAndRetiradaEnIsNull(usuario.getId(), areaId).isPresent()) {
            throw new ConflictException("Ya existe una habilitación vigente para el usuario y el área.");
        }
        var habilitacion = new HabilitacionCorreccionCerrada();
        habilitacion.setUsuarioId(usuario.getId());
        habilitacion.setAreaId(areaId);
        habilitacion.setOtorgadaPor(administrador);
        habilitacion.setOtorgadaEn(ahora);
        var resultado = respuesta(habilitaciones.saveAndFlush(habilitacion));
        auditoria.auditarCambioDeCatalogo(ENTIDAD, resultado.id(), "OTORGAR_HABILITACION", null, resultado);
        return resultado;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN')")
    @Transactional
    public void retirar(UUID id) {
        UUID administrador = requerirAdministradorVigente();
        var habilitacion = entidades.bloquear(HabilitacionCorreccionCerrada.class, id);
        if (habilitacion.getRetiradaEn() != null) {
            return;
        }
        var anterior = respuesta(habilitacion);
        habilitacion.setRetiradaPor(administrador);
        habilitacion.setRetiradaEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        auditoria.auditarCambioDeCatalogo(ENTIDAD, id, "RETIRAR_HABILITACION", anterior, respuesta(habilitacion));
    }

    UUID requerirVigente(UUID usuarioId, UUID areaId) {
        return habilitaciones.findByUsuarioIdAndAreaIdAndRetiradaEnIsNull(usuarioId, areaId)
                .map(HabilitacionCorreccionCerrada::getId)
                .orElseThrow(() -> new ForbiddenOperationException(
                        "Se requiere una habilitación vigente para corregir órdenes cerradas en el área."));
    }

    private UUID requerirAdministradorVigente() {
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("ADMIN")) {
            throw new ForbiddenOperationException("Se requiere el rol de Administración vigente.");
        }
        return actor.usuarioId();
    }

    private HabilitacionCorreccionCerradaResponseDto respuesta(HabilitacionCorreccionCerrada h) {
        return new HabilitacionCorreccionCerradaResponseDto(h.getId(), h.getUsuarioId(), h.getAreaId(),
                h.getOtorgadaPor(), h.getOtorgadaEn(), h.getRetiradaPor(), h.getRetiradaEn());
    }
}
