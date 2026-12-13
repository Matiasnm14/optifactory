package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.AlternativaMantenimiento;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.ConflictoMantenimiento;
import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Estado;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.repository.repos.RevisionPreventivaRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class VerificacionMantenimientoProgramado {

    private final RevisionPreventivaRepository revisiones;
    private final RecursoCompatibleRepository recursos;

    public VerificacionMantenimientoProgramado(RevisionPreventivaRepository revisiones,
                                               RecursoCompatibleRepository recursos) {
        this.revisiones = revisiones;
        this.recursos = recursos;
    }

    Resultado consultar(UUID lineaId, IntervaloConsulta periodo) {
        var conflictos = new ArrayList<ConflictoMantenimiento>();
        var maquinasSinVerificar = new HashSet<UUID>();
        for (var revision : revisiones.ventanasParaProgramar(
                lineaId, periodo.desdeExclusivo(), periodo.hastaExclusivo())) {
            var maquina = revision.getMaquina();
            Instant inicio = revision.getInicioIndisponibilidad();
            Instant fin = revision.getFinIndisponibilidad();
            if (inicio == null || fin == null || !fin.isAfter(inicio) || revision.getEstado() == null) {
                maquinasSinVerificar.add(maquina.getId());
                continue;
            }
            conflictos.add(new ConflictoMantenimiento(revision.getId(), maquina.getId(), maquina.getCodigo(),
                    maquina.getNombre(), inicio.isAfter(periodo.desde()) ? inicio : periodo.desde(),
                    fin.isBefore(periodo.hasta()) ? fin : periodo.hasta()));
        }
        Estado estado = !conflictos.isEmpty() ? Estado.CONFLICTOS
                : maquinasSinVerificar.isEmpty() ? Estado.SIN_CONFLICTOS : Estado.NO_VERIFICADO;
        return new Resultado(estado, conflictos, maquinasSinVerificar);
    }

    List<AlternativaMantenimiento> alternativas(UUID versionId, UUID lineaId, Resultado mantenimiento) {
        if (mantenimiento.conflictos().isEmpty()) {
            return List.of();
        }
        var afectadas = mantenimiento.conflictos().stream().map(ConflictoMantenimiento::maquinaId)
                .collect(Collectors.toSet());
        var compatibles = recursos.maquinasCompatibles(versionId, lineaId);
        var operacionesAfectadas = compatibles.stream()
                .filter(recurso -> afectadas.contains(recurso.getMaquinaId()))
                .map(RecursoCompatibleRepository.MaquinaCompatible::getOperacionId)
                .collect(Collectors.toSet());
        return compatibles.stream()
                .filter(recurso -> operacionesAfectadas.contains(recurso.getOperacionId()))
                .filter(recurso -> !afectadas.contains(recurso.getMaquinaId())
                        && !mantenimiento.maquinasSinVerificar().contains(recurso.getMaquinaId()))
                .map(recurso -> new AlternativaMantenimiento(recurso.getOperacionId(), recurso.getOperacionNombre(),
                        recurso.getMaquinaId(), recurso.getMaquinaCodigo(), recurso.getMaquinaNombre()))
                .toList();
    }

    record Resultado(Estado estado, List<ConflictoMantenimiento> conflictos, Set<UUID> maquinasSinVerificar) {
    }
}
