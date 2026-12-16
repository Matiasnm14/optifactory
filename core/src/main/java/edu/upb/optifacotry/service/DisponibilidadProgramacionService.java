package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.MaterialProgramacion;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Materiales;
import edu.upb.optifacotry.repository.entity.Articulo;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.repos.MaterialRequeridoRepository;
import edu.upb.optifacotry.repository.repos.OperacionProductoRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.CUBIERTO;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.FALTANTE;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.NO_VERIFICADO;

@Service
public class DisponibilidadProgramacionService {

    private final SeleccionProgramacion seleccion;
    private final OperacionProductoRepository operaciones;
    private final MaterialRequeridoRepository materiales;
    private final CoberturaPersonalProgramacion personal;
    private final MaterialesOrdenService inventario;

    public DisponibilidadProgramacionService(SeleccionProgramacion seleccion,
                                             OperacionProductoRepository operaciones, MaterialRequeridoRepository materiales,
                                             CoberturaPersonalProgramacion personal, MaterialesOrdenService inventario) {
        this.seleccion = seleccion;
        this.operaciones = operaciones;
        this.materiales = materiales;
        this.personal = personal;
        this.inventario = inventario;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DisponibilidadProgramacionResponseDto consultar(UUID ordenId, UUID lineaId, Instant inicio, Instant fin) {
        var intervalo = new IntervaloConsulta(inicio, fin);
        var propuesta = seleccion.consultar(ordenId, lineaId);
        return new DisponibilidadProgramacionResponseDto(lineaId, inicio, fin,
                requerimientoMateriales(ordenId, propuesta.versionId(), propuesta.orden().getCantidadObjetivo(), fin),
                personal.evaluar(propuesta.orden(), propuesta.linea(), intervalo));
    }

    private Materiales requerimientoMateriales(UUID ordenId, UUID versionId, BigDecimal objetivo, Instant fin) {
        var sinReceta = operaciones.findByVersion_Id(versionId, Pageable.unpaged()).stream()
                .map(OperacionProducto::getId).collect(Collectors.toCollection(TreeSet::new));
        BigDecimal objetivoVerificado = objetivo != null && objetivo.signum() > 0 ? objetivo : null;
        var inconsistentes = new HashSet<UUID>();
        var requeridos = new TreeMap<UUID, Requerimiento>();
        for (var requisito : materiales.findByOperacion_Version_IdOrderByIdAsc(versionId)) {
            UUID operacionId = requisito.getOperacion().getId();
            var articulo = requisito.getArticulo();
            var cantidad = requisito.getCantidadPorUnidad();
            if (articulo == null || articulo.getUnidad() == null || articulo.getUnidad().isBlank()
                    || cantidad == null || cantidad.signum() <= 0) {
                inconsistentes.add(operacionId);
                continue;
            }
            sinReceta.remove(operacionId);
            if (objetivoVerificado == null) {
                continue;
            }
            requeridos.merge(articulo.getId(), new Requerimiento(articulo, objetivoVerificado.multiply(cantidad)),
                    (a, b) -> new Requerimiento(a.articulo(), a.cantidad().add(b.cantidad())));
        }
        sinReceta.addAll(inconsistentes);
        if (requeridos.isEmpty()) {
            return new Materiales(NO_VERIFICADO, objetivoVerificado, List.copyOf(sinReceta), List.of());
        }
        var disponibilidad = inventario.paraProgramacion(ordenId, fin).stream()
                .collect(Collectors.toMap(MaterialesOrdenService.Material::articuloId, material -> material));
        var filas = requeridos.values().stream().map(requerido -> {
            var articulo = requerido.articulo();
            var saldo = disponibilidad.get(articulo.getId());
            var faltante = saldo != null && saldo.requerida() != null
                    && saldo.requerida().compareTo(requerido.cantidad()) == 0 ? saldo.faltante() : null;
            return new MaterialProgramacion(articulo.getId(), articulo.getNombre(), articulo.getUnidad(), requerido.cantidad(),
                    saldo == null ? null : saldo.coberturaUtilizable(), saldo == null ? null : saldo.disponible(), faltante);
        }).toList();
        boolean tieneFaltantes = filas.stream().anyMatch(fila -> fila.faltanteConfirmado() != null && fila.faltanteConfirmado().signum() > 0);
        boolean coberturaVerificada = sinReceta.isEmpty() && filas.stream().allMatch(fila -> fila.faltanteConfirmado() != null);
        var estado = tieneFaltantes ? FALTANTE : coberturaVerificada ? CUBIERTO : NO_VERIFICADO;
        return new Materiales(estado, objetivoVerificado, List.copyOf(sinReceta), filas);
    }

    private record Requerimiento(Articulo articulo, BigDecimal cantidad) {}
}
