package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Material;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Materiales;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.MaterialRequeridoRepository;
import edu.upb.optifacotry.repository.repos.OperacionProductoRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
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

import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.NO_VERIFICADO;

@Service
public class DisponibilidadProgramacionService {

    private final OrdenProduccionRepository ordenes;
    private final LineaRepository lineas;
    private final OperacionProductoRepository operaciones;
    private final MaterialRequeridoRepository materiales;
    private final CoberturaPersonalProgramacion personal;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DisponibilidadProgramacionService(OrdenProduccionRepository ordenes, LineaRepository lineas,
                                             OperacionProductoRepository operaciones, MaterialRequeridoRepository materiales,
                                             CoberturaPersonalProgramacion personal, PermisosService permisos,
                                             EntidadesJpa entidades) {
        this.ordenes = ordenes;
        this.lineas = lineas;
        this.operaciones = operaciones;
        this.materiales = materiales;
        this.personal = personal;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DisponibilidadProgramacionResponseDto consultar(UUID ordenId, UUID lineaId, Instant inicio, Instant fin) {
        var intervalo = new IntervaloConsulta(inicio, fin);
        var visibles = OrdenProduccionRepository.visibles(permisos.actorActual().areas());
        var orden = ordenes.findOne(visibles.and((r, q, c) -> c.equal(r.get("id"), ordenId)))
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        UUID versionId = entidades.id(orden.getVersion());
        if (versionId == null) {
            throw new ConflictException("La orden requiere una versión de producto para consultar la programación.");
        }
        var linea = lineas.findCompatibleConVersion(entidades.id(orden.getArea()), versionId, lineaId)
                .orElseThrow(() -> new ConflictException("La línea seleccionada no es compatible con la orden."));
        return new DisponibilidadProgramacionResponseDto(lineaId, inicio, fin,
                requerimientoMateriales(versionId, orden.getCantidadObjetivo()), personal.evaluar(orden, linea, intervalo));
    }

    private Materiales requerimientoMateriales(UUID versionId, BigDecimal objetivo) {
        var sinReceta = operaciones.findByVersion_Id(versionId, Pageable.unpaged()).stream()
                .map(OperacionProducto::getId).collect(Collectors.toCollection(TreeSet::new));
        BigDecimal objetivoVerificado = objetivo != null && objetivo.signum() > 0 ? objetivo : null;
        var inconsistentes = new HashSet<UUID>();
        var requeridos = new TreeMap<UUID, Material>();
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
            var material = new Material(articulo.getId(), articulo.getNombre(), articulo.getUnidad(),
                    objetivoVerificado.multiply(cantidad));
            requeridos.merge(articulo.getId(), material, (a, b) ->
                    new Material(a.articuloId(), a.nombre(), a.unidad(), a.cantidadRequerida().add(b.cantidadRequerida())));
        }
        sinReceta.addAll(inconsistentes);
        // El saldo utilizable debe venir del contrato de Inventario. Aquí solo se calcula el requerimiento.
        return new Materiales(NO_VERIFICADO, objetivoVerificado, List.copyOf(sinReceta), List.copyOf(requeridos.values()));
    }
}
