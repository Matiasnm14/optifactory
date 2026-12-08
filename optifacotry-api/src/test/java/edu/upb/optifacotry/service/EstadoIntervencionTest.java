package edu.upb.optifacotry.service;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Set;
import static edu.upb.optifacotry.service.EstadoIntervencion.*;
import static org.assertj.core.api.Assertions.assertThat;

class EstadoIntervencionTest {
    @Test
    void soloPermiteLasTransicionesDelCicloDefinido() {
        var permitidas = Map.of(
                PENDIENTE, Set.of(ASIGNADA),
                ASIGNADA, Set.of(EN_CURSO),
                EN_CURSO, Set.of(EN_ESPERA, COMPLETADA),
                EN_ESPERA, Set.of(EN_CURSO),
                COMPLETADA, Set.<EstadoIntervencion>of());
        for (var origen : EstadoIntervencion.values()) {
            for (var destino : EstadoIntervencion.values()) {
                assertThat(origen.puedeTransicionarA(destino))
                        .as("%s → %s", origen, destino).isEqualTo(permitidas.get(origen).contains(destino));
            }
            assertThat(origen.puedeTransicionarA(null)).isFalse();
        }
    }
}
