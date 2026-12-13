package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.ConflictoOrden;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Estado;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Pagina;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class ConflictosProgramacionService {

    private static final Sort ORDEN_CONFLICTOS = Sort.by("inicioProgramado", "id");

    private final OrdenProduccionRepository ordenes;
    private final SeleccionProgramacion seleccion;
    private final VerificacionMantenimientoProgramado mantenimiento;

    public ConflictosProgramacionService(OrdenProduccionRepository ordenes, SeleccionProgramacion seleccion,
                                         VerificacionMantenimientoProgramado mantenimiento) {
        this.ordenes = ordenes;
        this.seleccion = seleccion;
        this.mantenimiento = mantenimiento;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConflictosProgramacionResponseDto consultar(UUID ordenId, UUID lineaId, Instant inicio, Instant fin,
                                                       Pageable pageable) {
        var intervalo = new IntervaloConsulta(inicio, fin);
        var propuesta = seleccion.consultar(ordenId, lineaId);
        var ocupanLinea = OrdenProduccionRepository.ocupanLinea(ordenId, propuesta.areaId(), lineaId);
        var desdeConsulta = intervalo.desdeExclusivo();
        var hastaConsulta = intervalo.hastaExclusivo();
        var paginaOrdenada = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), ORDEN_CONFLICTOS);
        var solapamientos = ordenes.findAll(ocupanLinea.and(OrdenProduccionRepository.solapanProgramacion(
                desdeConsulta, hastaConsulta)), paginaOrdenada);
        long sinPeriodo = ordenes.count(ocupanLinea.and(OrdenProduccionRepository.tienenProgramacionIncierta(
                desdeConsulta, hastaConsulta)));
        var conflictos = solapamientos.map(orden -> new ConflictoOrden(orden.getId(), orden.getCodigo(), orden.getEstado(),
                orden.getInicioProgramado().isAfter(inicio) ? orden.getInicioProgramado() : inicio,
                orden.getFinProgramado().isBefore(fin) ? orden.getFinProgramado() : fin));
        var pagina = new Pagina(conflictos.getNumber(), conflictos.getSize(), conflictos.getTotalElements(),
                conflictos.getTotalPages());
        Estado estado = Estado.SIN_CONFLICTOS;
        if (conflictos.getTotalElements() > 0) {
            estado = Estado.CONFLICTOS;
        } else if (sinPeriodo > 0) {
            estado = Estado.NO_VERIFICADO;
        }
        var ventanas = mantenimiento.consultar(lineaId, intervalo);
        return new ConflictosProgramacionResponseDto(lineaId, inicio, fin, estado, sinPeriodo, conflictos.getContent(),
                pagina, ventanas.estado(), ventanas.conflictos(),
                mantenimiento.alternativas(propuesta.versionId(), lineaId, ventanas));
    }
}
