package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.EstadoLineaResponseDto;
import edu.upb.optifacotry.repository.dto.response.EstadoLineaResponseDto.OrdenActiva;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.repos.EstadoLineaSnapshot;
import edu.upb.optifacotry.repository.repos.EstadoOperativoRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenesActivasLineaRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MonitoreoLineaService {
    private final LineaRepository lineas;
    private final EstadoOperativoRepository estados;
    private final OrdenesActivasLineaRepository ordenes;
    private final PermisosService permisos;
    private final long vigenciaSegundos;

    public MonitoreoLineaService(LineaRepository lineas, EstadoOperativoRepository estados,
                                OrdenesActivasLineaRepository ordenes, PermisosService permisos,
                                @Value("${optifactory.monitoreo.vigencia-segundos:300}") long vigenciaSegundos) {
        if (vigenciaSegundos <= 0) {
            throw new IllegalArgumentException("La vigencia del monitoreo debe ser mayor que cero.");
        }
        this.lineas = lineas;
        this.estados = estados;
        this.ordenes = ordenes;
        this.permisos = permisos;
        this.vigenciaSegundos = vigenciaSegundos;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<EstadoLineaResponseDto> listar(UUID areaId, Pageable pageable) {
        for (var orden : pageable.getSort()) {
            if (!Set.of("id", "nombre", "activo").contains(orden.getProperty())) {
                throw new InvalidRequestException("Ordene el monitoreo por id, nombre o activo.");
            }
        }
        var filtro = LineaRepository.visibles(permisos.actorActual().areas());
        if (areaId != null) {
            filtro = filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("area").get("id"), areaId));
        }
        if (pageable.isPaged() && pageable.getSort().getOrderFor("id") == null) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort().and(Sort.by("id")));
        }
        var pagina = lineas.findAll(filtro, pageable);
        var respuestas = consultar(pagina.getContent(), Instant.now());
        return pagina.map(linea -> respuestas.get(linea.getId()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EstadoLineaResponseDto detalle(UUID id) {
        var filtro = LineaRepository.visibles(permisos.actorActual().areas());
        var linea = lineas.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
        return consultar(List.of(linea), Instant.now()).get(id);
    }

    private Map<UUID, EstadoLineaResponseDto> consultar(List<Linea> pagina, Instant ahora) {
        if (pagina.isEmpty()) {
            return Map.of();
        }
        Set<UUID> ids = pagina.stream().map(Linea::getId).collect(Collectors.toSet());
        var ultimos = estados.ultimosEstadosDeLineas(ids, ahora).stream()
                .collect(Collectors.toMap(EstadoLineaSnapshot::getLineaId, Function.identity()));
        Map<UUID, List<OrdenActiva>> activas = new HashMap<>();
        for (var orden : ordenes.buscarActivasDeLineas(ids)) {
            activas.computeIfAbsent(orden.getLinea().getId(), id -> new ArrayList<>())
                    .add(new OrdenActiva(orden.getId(), orden.getCodigo(), orden.getEstado()));
        }
        Map<UUID, EstadoLineaResponseDto> resultado = new HashMap<>();
        for (var linea : pagina) {
            var estado = ultimos.get(linea.getId());
            var ordenesLinea = List.copyOf(activas.getOrDefault(linea.getId(), List.of()));
            BigDecimal silencio = estado == null ? null : estado.getSilencioSegundos();
            BigDecimal limite = silencio != null && silencio.signum() > 0
                    ? silencio : BigDecimal.valueOf(vigenciaSegundos);
            String vigencia = estado == null ? "SIN_DATOS"
                    : vigente(estado.getUltimaActualizacion(), ahora, limite) ? "VIGENTE" : "ULTIMO_ESTADO_CONOCIDO";
            String comunicacion = estado == null ? "SIN_DATOS" : "MANUAL".equals(estado.getTipoFuente())
                    ? "NO_APLICA" : vigente(estado.getUltimaComunicacionValida(), ahora, limite)
                    ? "ACTUALIZADA" : "NO_ACTUALIZADA";
            resultado.put(linea.getId(), new EstadoLineaResponseDto(
                    linea.getId(), linea.getArea().getId(), linea.getNombre(), linea.getActivo(),
                    estado == null ? "SIN_DATOS" : estado.getEstado(),
                    estado == null ? null : estado.getTipoFuente(),
                    estado == null ? null : estado.getFuenteId(),
                    estado == null ? null : estado.getFuenteNombre(),
                    estado == null ? null : estado.getUltimaActualizacion(),
                    estado == null ? null : estado.getRecibidoEn(), vigencia,
                    estado == null ? null : estado.getUltimaComunicacionValida(), comunicacion,
                    ordenesLinea, ordenesLinea.size() > 1, "/api/v1/lineas/" + linea.getId() + "/estado"));
        }
        return resultado;
    }

    private boolean vigente(Instant fecha, Instant ahora, BigDecimal limiteSegundos) {
        if (fecha == null || fecha.isAfter(ahora)) {
            return false;
        }
        Duration edad = Duration.between(fecha, ahora);
        BigDecimal segundos = BigDecimal.valueOf(edad.getSeconds()).add(BigDecimal.valueOf(edad.getNano(), 9));
        return segundos.compareTo(limiteSegundos) <= 0;
    }
}
