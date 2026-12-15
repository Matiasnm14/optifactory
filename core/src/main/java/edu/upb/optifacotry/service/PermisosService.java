package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.UsuarioRepository;
import edu.upb.optifacotry.repository.repos.UsuarioRolRepository;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PermisosService {

    private final UsuarioRepository usuarios;
    private final UsuarioRolRepository asignaciones;
    private final EntidadesJpa entidades;
    private final ThreadLocal<ConsultaPeticion> consultaPeticion = new ThreadLocal<>();

    public PermisosService(UsuarioRepository usuarios, UsuarioRolRepository asignaciones, EntidadesJpa entidades) {
        this.usuarios = usuarios;
        this.asignaciones = asignaciones;
        this.entidades = entidades;
    }

    public void iniciarPeticion() {
        consultaPeticion.set(new ConsultaPeticion());
    }

    public void terminarPeticion() {
        consultaPeticion.remove();
    }

    @Transactional(readOnly = true)
    public boolean tieneAlgunRol(String... codigos) {
        return actorAutorizable().filter(actor -> Arrays.stream(codigos).anyMatch(actor.roles()::contains)).isPresent();
    }

    @Transactional(readOnly = true)
    public boolean puedeConsultarParadas() {
        return tieneAlgunRol("OPERACION", "SUPERVISION_PRODUCCION", "MANTENIMIENTO", "RESPONSABLE_MANTENIMIENTO");
    }

    @Transactional(readOnly = true)
    public boolean tieneCuentaActiva() {
        return actorAutorizable().isPresent();
    }

    private Optional<Actor> actorAutorizable() {
        try {
            return Optional.of(actorActual());
        } catch (ForbiddenOperationException e) {
            return Optional.empty();
        }
    }

    @Transactional(readOnly = true)
    public Actor actorActual() {
        return resolverActor(false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Actor actorActualParaEscritura() {
        return resolverActor(true);
    }

    private Actor resolverActor(boolean bloquearUsuario) {
        Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion == null || !autenticacion.isAuthenticated()
                || autenticacion instanceof AnonymousAuthenticationToken) {
            throw new ForbiddenOperationException("Se requiere una sesión autenticada.");
        }

        ConsultaPeticion consulta = consultaPeticion.get();
        if (!bloquearUsuario && consulta != null && consulta.autenticacion == autenticacion) {
            return consulta.actor;
        }

        List<Usuario> coincidencias = usuarios.findTop2ByReferenciaAutenticacion(autenticacion.getName());
        if (coincidencias.size() != 1) {
            throw new ForbiddenOperationException("Se requiere un usuario activo asociado a la identidad autenticada.");
        }

        Usuario usuario = coincidencias.getFirst();
        if (bloquearUsuario) {
            // Comparte la fila con otras autorizaciones y serializa los cambios de cuenta y roles.
            usuario = usuarios.findForAuthorizationById(usuario.getId()).orElseThrow(() ->
                    new ForbiddenOperationException("Se requiere un usuario activo asociado a la identidad autenticada."));
            entidades.refrescar(usuario);
        }
        if (!Boolean.TRUE.equals(usuario.getActivo()) || !autenticacion.getName().equals(usuario.getReferenciaAutenticacion())) {
            throw new ForbiddenOperationException("Se requiere un usuario activo asociado a la identidad autenticada.");
        }
        Set<UUID> areas = areasAsignadas(usuario);
        Set<String> roles = asignaciones.findCodigosVigentes(usuario.getId(), Instant.now()).stream()
                .filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
        Actor actor = new Actor(usuario.getId(), areas, roles);
        if (consulta != null) {
            consulta.actor = actor;
            consulta.autenticacion = autenticacion;
        }
        return actor;
    }

    static Set<UUID> areasAsignadas(Usuario usuario) {
        return usuario.getAreasIds() == null ? Set.of()
                : Arrays.stream(usuario.getAreasIds()).filter(Objects::nonNull).collect(Collectors.toUnmodifiableSet());
    }

    public record Actor(UUID usuarioId, Set<UUID> areas, Set<String> roles) {
    }

    private static class ConsultaPeticion {

        private Authentication autenticacion;
        private Actor actor;
    }
}
