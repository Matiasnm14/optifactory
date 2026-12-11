package edu.upb.optifacotry.service;

import java.util.Set;

enum TipoAlerta {
    PARADA_MAQUINA("ALTA", Set.of("SUPERVISION_PRODUCCION")),
    PERDIDA_CONEXION("MEDIA", Set.of("SUPERVISION_PRODUCCION", "MANTENIMIENTO", "RESPONSABLE_MANTENIMIENTO"));

    final String gravedad;
    final Set<String> destinatarios;

    TipoAlerta(String gravedad, Set<String> destinatarios) {
        this.gravedad = gravedad;
        this.destinatarios = destinatarios;
    }
}
