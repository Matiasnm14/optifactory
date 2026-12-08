package edu.upb.optifacotry.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

final class CoberturaPersonal {

    private CoberturaPersonal() {
    }

    static int minima(IntervaloConsulta intervalo, List<Tramo> tramos) {
        var cambios = new TreeMap<Instant, Map<UUID, Integer>>();
        cambios.put(intervalo.desde(), new HashMap<>());
        for (Tramo tramo : tramos) {
            Tramo dentro = tramo.interseccion(intervalo);
            if (dentro != null) {
                cambios.computeIfAbsent(dentro.inicio(), instante -> new HashMap<>())
                        .merge(dentro.personaId(), 1, Integer::sum);
                cambios.computeIfAbsent(dentro.fin(), instante -> new HashMap<>())
                        .merge(dentro.personaId(), -1, Integer::sum);
            }
        }

        var presentes = new HashMap<UUID, Integer>();
        int minimo = Integer.MAX_VALUE;
        for (var cambio : cambios.headMap(intervalo.hasta()).values()) {
            for (var movimiento : cambio.entrySet()) {
                presentes.compute(movimiento.getKey(), (personaId, cantidad) -> {
                    int total = (cantidad == null ? 0 : cantidad) + movimiento.getValue();
                    return total > 0 ? total : null;
                });
            }
            minimo = Math.min(minimo, presentes.size());
        }
        return minimo;
    }

    static List<Tramo> disponiblesEn(Tramo asignacion, List<Tramo> disponibles, List<Tramo> ausenciasOrdenadas) {
        var intervaloAsignado = new IntervaloConsulta(asignacion.inicio(), asignacion.fin());
        var cobertura = new ArrayList<Tramo>();
        for (Tramo disponible : disponibles) {
            Tramo dentro = disponible.interseccion(intervaloAsignado);
            if (dentro != null) {
                descontarAusencias(dentro, ausenciasOrdenadas, cobertura);
            }
        }
        return cobertura;
    }

    private static void descontarAusencias(Tramo disponible, List<Tramo> ausenciasOrdenadas, List<Tramo> cobertura) {
        Instant inicio = disponible.inicio();
        for (Tramo ausencia : ausenciasOrdenadas) {
            if (!ausencia.inicio().isBefore(disponible.fin())) {
                break;
            }
            if (!ausencia.fin().isAfter(inicio)) {
                continue;
            }
            if (ausencia.inicio().isAfter(inicio)) {
                cobertura.add(new Tramo(disponible.personaId(), inicio, ausencia.inicio()));
            }
            inicio = ausencia.fin();
            if (!inicio.isBefore(disponible.fin())) {
                return;
            }
        }
        cobertura.add(new Tramo(disponible.personaId(), inicio, disponible.fin()));
    }

    record Tramo(UUID personaId, Instant inicio, Instant fin) {

        Tramo interseccion(IntervaloConsulta intervalo) {
            Instant desde = inicio.isAfter(intervalo.desde()) ? inicio : intervalo.desde();
            Instant hasta = fin.isBefore(intervalo.hasta()) ? fin : intervalo.hasta();
            return hasta.isAfter(desde) ? new Tramo(personaId, desde, hasta) : null;
        }
    }
}
