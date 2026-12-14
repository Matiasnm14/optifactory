package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Cobertura;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Metrica;
import edu.upb.optifacotry.repository.dto.response.IndicadoresOperacionResponseDto.Motivo;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
public class IndicadoresOperacionService {
    private final LineaRepository lineas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final HorarioPlanta horarioPlanta;
    private final IndicadoresProduccion produccion;
    private final IndicadoresParadas paradas;

    IndicadoresOperacionService(LineaRepository lineas, PermisosService permisos, EntidadesJpa entidades,
                                 HorarioPlanta horarioPlanta, IndicadoresProduccion produccion,
                                 IndicadoresParadas paradas) {
        this.lineas = lineas;
        this.permisos = permisos;
        this.entidades = entidades;
        this.horarioPlanta = horarioPlanta;
        this.produccion = produccion;
        this.paradas = paradas;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION', 'AUDITORIA')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public IndicadoresOperacionResponseDto consultar(UUID lineaId, Instant desde, Instant hasta) {
        if (desde == null || hasta == null || !desde.isBefore(hasta)) {
            throw new InvalidRequestException("Desde debe ser anterior a hasta.");
        }
        Instant horaConsulta = Instant.now();
        var areas = permisos.actorActual().areas();
        var linea = lineas.findOne(LineaRepository.visibles(areas)
                        .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), lineaId)))
                .orElseThrow(() -> new ResourceNotFoundException(lineaId));
        UUID area = entidades.id(linea.getArea());
        boolean actual = hasta.isAfter(horaConsulta);
        Instant corte = actual ? horaConsulta : hasta;
        var periodo = new Periodo(desde, hasta, corte, actual);
        return new IndicadoresOperacionResponseDto(lineaId, desde, hasta, corte, horarioPlanta.zonaHoraria(),
                produccion.calcular(lineaId, area, periodo), paradas.calcular(lineaId, area, periodo));
    }

    record Periodo(Instant desde, Instant hasta, Instant corte, boolean actual) {
        boolean observado() {
            return desde.isBefore(corte);
        }

        boolean contieneFin(Instant fin) {
            return fin != null && !fin.isBefore(desde) && fin.isBefore(hasta);
        }
    }

    static Metrica metrica(String definicion, String unidad, List<String> fuentes, BigDecimal valor,
                           Collection<Motivo> motivos) {
        Cobertura cobertura = valor == null ? Cobertura.SIN_DATOS
                : motivos.isEmpty() ? Cobertura.COMPLETA : Cobertura.PARCIAL;
        return new Metrica(definicion, unidad, fuentes, valor, cobertura, List.copyOf(motivos));
    }
}
