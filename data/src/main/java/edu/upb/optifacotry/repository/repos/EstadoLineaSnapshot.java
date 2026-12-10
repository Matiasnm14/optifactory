package edu.upb.optifacotry.repository.repos;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Proyección del último estado válido explícitamente asociado a una línea. */
public interface EstadoLineaSnapshot {
    UUID getLineaId();
    String getEstado();
    String getTipoFuente();
    UUID getFuenteId();
    String getFuenteNombre();
    Instant getUltimaActualizacion();
    Instant getRecibidoEn();
    Instant getUltimaComunicacionValida();
    BigDecimal getSilencioSegundos();
}
