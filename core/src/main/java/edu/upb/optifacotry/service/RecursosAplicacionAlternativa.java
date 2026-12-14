package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto.Maquinas;
import edu.upb.optifacotry.repository.dto.response.PrevisualizacionAlternativaResponseDto.Material;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.ReservaMaterial;
import edu.upb.optifacotry.repository.entity.UsoInventario;
import edu.upb.optifacotry.repository.repos.HistorialDisponibilidadRetornoRepository;
import edu.upb.optifacotry.repository.repos.MaterialRequeridoRepository;
import edu.upb.optifacotry.repository.repos.ReservaMaterialRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
class RecursosAplicacionAlternativa {
    private final DatosAlternativasOperativas datos;
    private final RevisionPreventivaService mantenimiento;
    private final HistorialDisponibilidadRetornoRepository retornos;
    private final MaterialRequeridoRepository recetas;
    private final ReservaMaterialRepository reservas;
    private final SaldoInventarioCalidad saldo;
    private final EntidadesJpa entidades;
    private final HorarioPlanta horario;

    RecursosAplicacionAlternativa(DatosAlternativasOperativas datos, RevisionPreventivaService mantenimiento,
            HistorialDisponibilidadRetornoRepository retornos, MaterialRequeridoRepository recetas,
            ReservaMaterialRepository reservas, SaldoInventarioCalidad saldo, EntidadesJpa entidades,
            HorarioPlanta horario) {
        this.datos = datos;
        this.mantenimiento = mantenimiento;
        this.retornos = retornos;
        this.recetas = recetas;
        this.reservas = reservas;
        this.saldo = saldo;
        this.entidades = entidades;
        this.horario = horario;
    }

    List<Maquinas> maquinas(UUID version, UUID linea, UUID area, Instant inicio, Instant fin) {
        var candidatos = datos.candidatos(version, linea);
        var ids = candidatos.stream().map(DatosAlternativasOperativas.Recurso::maquina)
                .filter(Objects::nonNull).distinct().sorted().toList();
        if (ids.isEmpty()) return List.of();

        var bloqueadas = new HashSet<>(datos.maquinasConParada(linea, null, inicio, fin));
        mantenimiento.ventanas(inicio, fin).forEach(v -> bloqueadas.add(v.maquinaId()));
        // Las paradas se comprueban en el intervalo. Las evaluaciones de retorno son restricciones vigentes.
        var comprobadas = new HashSet<UUID>();
        retornos.restricciones(ids, Set.of(area), null).forEach(r -> {
            comprobadas.add(r.getMaquinaId());
            if (Boolean.TRUE.equals(r.getEvaluacionPendiente()) || Boolean.TRUE.equals(r.getIntervencion())) {
                bloqueadas.add(r.getMaquinaId());
            }
        });
        retornos.ultimos(ids).stream()
                .filter(r -> !"DISPONIBLE".equals(r.getEstado()))
                .forEach(r -> bloqueadas.add(entidades.id(r.getMaquina())));

        var porOperacion = candidatos.stream().collect(Collectors.groupingBy(DatosAlternativasOperativas.Recurso::operacion,
                TreeMap::new, Collectors.toList()));
        return porOperacion.entrySet().stream().map(e -> new Maquinas(e.getKey(), e.getValue().stream()
                .map(DatosAlternativasOperativas.Recurso::maquina).filter(Objects::nonNull)
                .filter(id -> comprobadas.contains(id) && !bloqueadas.contains(id)).distinct().sorted().toList())).toList();
    }

    List<Material> materiales(OrdenProduccion orden, UUID version, BigDecimal pendiente, Instant fin, boolean bloquear,
                               Map<String, String> restricciones, Map<String, String> sinVerificar) {
        var receta = recetas.findByOperacion_Version_IdOrderByIdAsc(version);
        var requerida = datos.requerimientos(version, pendiente);
        if (receta.isEmpty() || receta.stream().anyMatch(fila -> fila.getArticulo() == null
                || !Boolean.TRUE.equals(fila.getArticulo().getActivo()) || fila.getArticulo().getUnidad() == null
                || fila.getArticulo().getUnidad().isBlank() || fila.getCantidadPorUnidad() == null
                || fila.getCantidadPorUnidad().signum() <= 0)) {
            sinVerificar.put("MATERIALES", "La orden no tiene una receta de materiales verificable.");
        }
        if (bloquear) {
            requerida.stream().map(r -> r.articuloId()).distinct().sorted()
                    .forEach(id -> entidades.bloquear(Articulo.class, id));
        }
        LocalDate ultimoDiaIncluido = fin.minusNanos(1).atZone(ZoneId.of(horario.zonaHoraria())).toLocalDate();
        var activas = reservas.findByOrden_IdAndEstadoIgnoreCaseOrderByIdAsc(orden.getId(), "ACTIVA");
        var resultado = new ArrayList<Material>();
        for (var material : requerida) {
            BigDecimal cubierta = BigDecimal.ZERO;
            var verificadas = new ArrayList<UUID>();
            for (var reserva : activas) {
                if (!material.articuloId().equals(entidades.id(reserva.getArticulo()))) continue;
                try {
                    if (!utilizable(reserva, ultimoDiaIncluido)) continue;
                    cubierta = cubierta.add(reserva.getCantidad());
                    verificadas.add(reserva.getId());
                } catch (ConflictException e) {
                    sinVerificar.put("SALDO_" + material.articuloId(),
                            "No se pudo verificar el saldo de " + material.nombre() + ".");
                }
            }
            if (cubierta.compareTo(material.cantidadRequerida()) < 0) {
                restricciones.put("MATERIAL_" + material.articuloId(),
                        "Faltan reservas utilizables de " + material.nombre() + " para el pendiente de la orden.");
            }
            resultado.add(new Material(material.articuloId(), material.nombre(), material.unidad(),
                    material.cantidadRequerida(), cubierta, verificadas));
        }
        return resultado;
    }

    private boolean utilizable(ReservaMaterial reserva, LocalDate ultimoDiaIncluido) {
        var articulo = reserva.getArticulo();
        var almacen = reserva.getAlmacen();
        var lote = reserva.getLote();
        var cantidad = reserva.getCantidad();
        if (almacen == null || !Boolean.TRUE.equals(almacen.getActivo()) || cantidad == null || cantidad.signum() <= 0
                || articulo.getRequiereLote() == null || (lote != null) != articulo.getRequiereLote()) return false;
        if (lote != null && (!articulo.getId().equals(entidades.id(lote.getArticulo()))
                || (lote.getVencimiento() != null && ultimoDiaIncluido.isAfter(lote.getVencimiento())))) return false;
        return saldo.utilizable(articulo.getId(), almacen.getId(), entidades.id(lote), lote == null, reserva.getId(),
                UsoInventario.CONSUMO_PRODUCCION, null, BigDecimal.ZERO).compareTo(cantidad) >= 0;
    }
}
