package edu.upb.optifacotry.service;

import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

@Component
class BloqueoRecursosAlternativa {
    private final JdbcTemplate jdbc;

    BloqueoRecursosAlternativa(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void protegerVerificacionFinal() {
        // SHARE mantiene estables los recursos leídos, incluidos los cambios de lote y de receta.
        // NOWAIT evita esperar por una escritura que a su vez pueda necesitar la orden o línea ya bloqueada.
        try {
            jdbc.execute("""
                    LOCK TABLE asignaciones_personal, capacitaciones, capacitaciones_requeridas_linea,
                               historial_disponibilidad_retorno, intervenciones, lotes, maquinas, materiales_requeridos,
                               paradas, periodos_personal,
                               persona_capacitaciones, personas, recursos_compatibles, retornos_servicio,
                               revisiones_preventivas, trabajos_intervencion, usuarios
                    IN SHARE MODE NOWAIT
                    """);
        } catch (DataAccessException e) {
            if (e.getMostSpecificCause() instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                throw new ConflictException("Se están actualizando los recursos. La programación y los recursos quedaron "
                        + "pendientes. Vuelve a verificar la alternativa antes de confirmar.");
            }
            throw e;
        }
    }
}
