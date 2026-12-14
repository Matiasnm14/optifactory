package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadRetornoResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialDisponibilidadRetornoResponseDto;
import edu.upb.optifacotry.repository.entity.HistorialDisponibilidadRetorno;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.RetornoServicio;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.HistorialDisponibilidadRetornoRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DisponibilidadRetornoService {
    private final HistorialDisponibilidadRetornoRepository historial;
    private final MaquinaRepository maquinas;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public DisponibilidadRetornoService(HistorialDisponibilidadRetornoRepository historial, MaquinaRepository maquinas,
            PermisosService permisos, EntidadesJpa entidades) {
        this.historial = historial;
        this.maquinas = maquinas;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(RetornoServicio evaluacion, String evento, Usuario usuario, Instant fecha) {
        var cambio = new HistorialDisponibilidadRetorno();
        cambio.setMaquina(evaluacion.getMaquina());
        cambio.setEvaluacion(evaluacion);
        cambio.setEvento(evento);
        String motivo = evento;
        if ("RETORNO_APROBADO".equals(evento)) {
            Maquina maquina = evaluacion.getMaquina();
            UUID maquinaId = entidades.id(maquina);
            var restricciones = historial.restricciones(List.of(maquinaId), permisos.actorActual().areas(), fecha)
                    .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException(maquinaId));
            String bloqueo = motivoRestriccion(maquina, restricciones);
            if (bloqueo != null) motivo = bloqueo;
        }
        cambio.setEstado("RETORNO_APROBADO".equals(motivo) ? "DISPONIBLE" : "NO_DISPONIBLE");
        cambio.setMotivo(motivo);
        cambio.setResponsable(usuario);
        cambio.setOcurridoEn(fecha);
        historial.saveAndFlush(cambio);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<DisponibilidadRetornoResponseDto> listar(Pageable pageable) {
        Pageable ordenado = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("id"));
        var areas = permisos.actorActual().areas();
        var pagina = maquinas.findAll(MaquinaRepository.visibles(areas), ordenado);
        var estados = calcularDisponibilidad(pagina.getContent(), areas);
        return pagina.map(m -> estados.getOrDefault(m.getId(), sinRegistro(m)));
    }

    Set<UUID> habilitadasParaProgramar(List<UUID> ids, UUID areaId) {
        var areas = Set.of(areaId);
        var visibles = maquinas.findAll(MaquinaRepository.visibles(areas)
                .and((raiz, consulta, criterios) -> raiz.get("id").in(ids)));
        // Una máquina activa sin historial puede programarse si la consulta confirma que no tiene restricciones.
        return calcularDisponibilidad(visibles, areas).values().stream()
                .filter(d -> "DISPONIBLE".equals(d.estado()) || "SIN_REGISTRO".equals(d.estado()))
                .map(DisponibilidadRetornoResponseDto::maquinaId).collect(Collectors.toSet());
    }

    private Map<UUID, DisponibilidadRetornoResponseDto> calcularDisponibilidad(List<Maquina> equipos, Set<UUID> areas) {
        if (equipos.isEmpty()) return Map.of();
        var ids = equipos.stream().map(Maquina::getId).toList();
        var ultimos = historial.ultimos(ids).stream()
                .collect(Collectors.toMap(h -> entidades.id(h.getMaquina()), h -> h));
        var restricciones = historial.restricciones(ids, areas, null).stream()
                .collect(Collectors.toMap(HistorialDisponibilidadRetornoRepository.Restricciones::getMaquinaId, r -> r));
        var estados = new HashMap<UUID, DisponibilidadRetornoResponseDto>();
        for (var maquina : equipos) {
            var restriccion = restricciones.get(maquina.getId());
            if (restriccion == null) continue;
            String bloqueo = motivoRestriccion(maquina, restriccion);
            var ultimo = ultimos.get(maquina.getId());
            String estado = bloqueo != null ? "NO_DISPONIBLE" : ultimo == null ? "SIN_REGISTRO" : ultimo.getEstado();
            String motivo = bloqueo != null ? bloqueo : ultimo == null ? "SIN_REGISTRO" : ultimo.getMotivo();
            estados.put(maquina.getId(), new DisponibilidadRetornoResponseDto(maquina.getId(), maquina.getCodigo(),
                    maquina.getNombre(), estado, motivo, ultimo == null ? null : ultimo.getOcurridoEn()));
        }
        return estados;
    }

    private DisponibilidadRetornoResponseDto sinRegistro(Maquina maquina) {
        return new DisponibilidadRetornoResponseDto(maquina.getId(), maquina.getCodigo(), maquina.getNombre(),
                "SIN_REGISTRO", "SIN_REGISTRO", null);
    }

    private String motivoRestriccion(Maquina maquina, HistorialDisponibilidadRetornoRepository.Restricciones restricciones) {
        if (Boolean.FALSE.equals(maquina.getActivo())) return "MAQUINA_INACTIVA";
        if (maquina.getActivo() == null) return "ESTADO_MAQUINA_DESCONOCIDO";
        if (Boolean.TRUE.equals(restricciones.getSuspension())) return "SUSPENSION_SEGURIDAD";
        if (Boolean.TRUE.equals(restricciones.getParada())) return "PARADA";
        if (Boolean.TRUE.equals(restricciones.getIntervencion())) return "INTERVENCION";
        if (Boolean.TRUE.equals(restricciones.getEvaluacionPendiente())) return "EVALUACION_PENDIENTE";
        return null;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<HistorialDisponibilidadRetornoResponseDto> historial(UUID maquinaId, Pageable pageable) {
        var areas = permisos.actorActual().areas();
        if (!maquinas.exists(MaquinaRepository.visibles(areas).and((r, q, c) -> c.equal(r.get("id"), maquinaId))))
            throw new ResourceNotFoundException(maquinaId);
        Pageable ordenado = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Order.desc("orden")));
        return historial.findAll(HistorialDisponibilidadRetornoRepository.visibles(areas)
                .and((r, q, c) -> c.equal(r.get("maquina").get("id"), maquinaId)), ordenado)
                .map(h -> new HistorialDisponibilidadRetornoResponseDto(h.getId(), maquinaId, entidades.id(h.getEvaluacion()),
                        h.getEvento(), h.getEstado(), h.getMotivo(), entidades.id(h.getResponsable()), h.getOcurridoEn()));
    }
}
