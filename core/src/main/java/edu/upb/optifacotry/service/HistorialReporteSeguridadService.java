package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.HistorialReporteSeguridadResponseDto;
import edu.upb.optifacotry.repository.dto.response.HistorialReporteSeguridadResponseDto.Accion;
import edu.upb.optifacotry.repository.dto.response.HistorialReporteSeguridadResponseDto.Alcance;
import edu.upb.optifacotry.repository.dto.response.HistorialReporteSeguridadResponseDto.Evento;
import edu.upb.optifacotry.repository.dto.response.HistorialReporteSeguridadResponseDto.Tipo;
import edu.upb.optifacotry.repository.entity.AuditoriaCambio;
import edu.upb.optifacotry.repository.entity.BaseEntity;
import edu.upb.optifacotry.repository.repos.AccionSeguridadRepository;
import edu.upb.optifacotry.repository.repos.AuditoriaCambioRepository;
import edu.upb.optifacotry.repository.repos.ReporteSeguridadRepository;
import edu.upb.optifacotry.repository.repos.SuspensionActividadRepository;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class HistorialReporteSeguridadService {

    private static final Comparator<Evento> CRONOLOGIA = Comparator
            .comparing(Evento::ocurridoEn, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Evento::tipo).thenComparing(Evento::registroId);

    private final ReporteSeguridadRepository reportes;
    private final AccionSeguridadRepository acciones;
    private final SuspensionActividadRepository suspensiones;
    private final AuditoriaCambioRepository auditoria;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public HistorialReporteSeguridadService(ReporteSeguridadRepository reportes, AccionSeguridadRepository acciones,
                                            SuspensionActividadRepository suspensiones, AuditoriaCambioRepository auditoria,
                                            PermisosService permisos, EntidadesJpa entidades) {
        this.reportes = reportes;
        this.acciones = acciones;
        this.suspensiones = suspensiones;
        this.auditoria = auditoria;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SEGURIDAD_INDUSTRIAL')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistorialReporteSeguridadResponseDto consultar(UUID reporteId) {
        var areas = permisos.actorActual().areas();
        var reporte = reportes.findOne(ReporteSeguridadRepository.visibles(areas, null)
                        .and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), reporteId)))
                .orElseThrow(() -> new ResourceNotFoundException(reporteId));

        var eventos = new ArrayList<Evento>();
        eventos.add(new Evento(Tipo.REPORTE_REGISTRADO, reporteId, reporte.getReportadoEn(),
                entidades.id(reporte.getAutor()), ReporteSeguridadService.ESTADO_INICIAL, null, null));

        var accionesDelReporte = acciones.findByReporte_Id(reporteId);
        var auditoriaAcciones = cambios(AuditoriaSeguridad.ACCIONES, accionesDelReporte);
        for (var accion : accionesDelReporte) {
            var cambio = auditoriaAcciones.get(new Cambio(accion.getId(), AuditoriaSeguridad.ASIGNAR_ACCION));
            var detalle = new Accion(accion.getAccion(), entidades.id(accion.getResponsable()),
                    accion.getFechaObjetivo(), accion.getEstado());
            eventos.add(new Evento(Tipo.ACCION_ASIGNADA, accion.getId(), cambio == null ? null : cambio.getOcurridoEn(),
                    cambio == null ? null : entidades.id(cambio.getUsuario()), null, detalle, null));
        }

        var suspensionesVisibles = suspensiones.findAll(SuspensionActividadRepository.delReporte(reporteId)
                .and(SuspensionActividadRepository.visibles(areas)));
        var auditoriaSuspensiones = cambios(AuditoriaSeguridad.SUSPENSIONES, suspensionesVisibles);
        for (var suspension : suspensionesVisibles) {
            UUID id = suspension.getId();
            var alcance = new Alcance(entidades.id(suspension.getArea()), entidades.id(suspension.getLinea()),
                    entidades.id(suspension.getOperacionOrden()), suspension.getMotivo());
            eventos.add(new Evento(Tipo.ACTIVIDAD_SUSPENDIDA, id, suspension.getInicio(),
                    entidades.id(suspension.getSuspendidoPor()),
                    estado(auditoriaSuspensiones.get(new Cambio(id, AuditoriaSeguridad.SUSPENDER))), null, alcance));
            if (suspension.getReanudadoEn() != null || suspension.getReanudadoPor() != null) {
                eventos.add(new Evento(Tipo.REANUDACION_AUTORIZADA, id, suspension.getReanudadoEn(),
                        entidades.id(suspension.getReanudadoPor()),
                        estado(auditoriaSuspensiones.get(new Cambio(id, AuditoriaSeguridad.REANUDAR))), null, alcance));
            }
        }
        eventos.sort(CRONOLOGIA);
        return new HistorialReporteSeguridadResponseDto(reporteId, reporte.getEstado(), List.copyOf(eventos));
    }

    private Map<Cambio, AuditoriaCambio> cambios(String entidad, List<? extends BaseEntity> registros) {
        if (registros.isEmpty()) {
            return Map.of();
        }
        var ids = registros.stream().map(BaseEntity::getId).toList();
        var cambios = new HashMap<Cambio, AuditoriaCambio>();
        for (var cambio : auditoria.findByEntidadAndRegistroIdInOrderByOcurridoEnAscIdAsc(entidad, ids)) {
            cambios.putIfAbsent(new Cambio(cambio.getRegistroId(), cambio.getAccion()), cambio);
        }
        return cambios;
    }

    private static String estado(AuditoriaCambio cambio) {
        return cambio == null || cambio.getValoresNuevos() == null ? null
                : cambio.getValoresNuevos().path(AuditoriaSeguridad.ESTADO_REPORTE).asText(null);
    }

    private record Cambio(UUID registroId, String accion) {
    }
}
