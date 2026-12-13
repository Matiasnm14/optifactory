package edu.upb.optifacotry.controller;

import edu.upb.optifacotry.service.PermisosService;
import java.security.Principal;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SesionController {
    private final PermisosService permisos;

    public SesionController(PermisosService permisos) {
        this.permisos = permisos;
    }

    @GetMapping("/api/v1/sesion")
    public SesionResponse sesion(Principal principal) {
        var actor = permisos.actorActual();
        return new SesionResponse(actor.usuarioId(), principal.getName(), actor.roles());
    }

    public record SesionResponse(UUID usuarioId, String usuario, Set<String> roles) {}
}
