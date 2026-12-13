package edu.upb.optifacotry.repository.entity;

public enum DecisionLote {
    LIBERACION, REPROCESO, DEVOLUCION, DESCARTE;

    public boolean requiereSalida() {
        return this == DEVOLUCION || this == DESCARTE;
    }
}
