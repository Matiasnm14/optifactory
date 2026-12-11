package edu.upb.optifacotry.service;

/** Estados y transiciones definidos para el seguimiento de una intervención. */
public enum EstadoIntervencion {
    PENDIENTE,
    ASIGNADA,
    EN_CURSO,
    EN_ESPERA,
    COMPLETADA;

    public boolean puedeTransicionarA(EstadoIntervencion destino) {
        if (destino == null) return false;
        return switch (this) {
            case PENDIENTE -> destino == ASIGNADA;
            case ASIGNADA -> destino == EN_CURSO;
            case EN_CURSO -> destino == EN_ESPERA || destino == COMPLETADA;
            case EN_ESPERA -> destino == EN_CURSO;
            case COMPLETADA -> false;
        };
    }
}
