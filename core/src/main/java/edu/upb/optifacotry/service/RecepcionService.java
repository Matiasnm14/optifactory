package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RecepcionRequestDto;
import edu.upb.optifacotry.repository.dto.response.RecepcionResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Lote;
import edu.upb.optifacotry.repository.entity.Proveedor;
import edu.upb.optifacotry.repository.entity.Recepcion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.DetalleRecepcionRepository;
import edu.upb.optifacotry.repository.repos.RecepcionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;

@Service
public class RecepcionService {
    private final RecepcionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final AreaRepository areas;
    private final DetalleRecepcionRepository detalles;
    private final AuditoriaCambioService auditoria;
    private final JsonMapper json;
    private final ContextoCalidadLote contextoCalidad;
    private final JdbcTemplate jdbc;

    public RecepcionService(RecepcionRepository repository, PermisosService permisos, EntidadesJpa entidades,
                            AreaRepository areas, DetalleRecepcionRepository detalles,
                            AuditoriaCambioService auditoria, JsonMapper json, ContextoCalidadLote contextoCalidad,
                            JdbcTemplate jdbc) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.areas = areas;
        this.detalles = detalles;
        this.auditoria = auditoria;
        this.json = json;
        this.contextoCalidad = contextoCalidad;
        this.jdbc = jdbc;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public Page<RecepcionResponseDto> findAll(Pageable pageable) {
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) return Page.empty(pageable);
        return repository.findAll((r, q, c) -> r.get("area").get("id").in(areas), pageable)
                .map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional(readOnly = true)
    public RecepcionResponseDto findById(UUID id) {
        return respuesta(buscar(id));
    }

    private Recepcion buscar(UUID id) {
        var areas = permisos.actorActual().areas();
        Specification<Recepcion> visible = (r, q, c) -> areas.isEmpty() ? c.disjunction()
                : c.and(c.equal(r.get("id"), id), r.get("area").get("id").in(areas));
        return repository.findOne(visible).orElseThrow(() -> new ResourceNotFoundException(id));
    }

    Recepcion bloquearVisible(UUID id) {
        buscar(id);
        var recepcion = entidades.bloquear(Recepcion.class, id);
        entidades.refrescar(recepcion);
        UUID area = entidades.id(recepcion.getArea());
        if (area == null || !permisos.actorActual().areas().contains(area)) {
            throw new ResourceNotFoundException(id);
        }
        return recepcion;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('INVENTARIO')")
    @Transactional
    public RecepcionResponseDto create(RecepcionRequestDto request) {
        var actor = permisos.actorActual();
        if (request.proveedorId() == null || request.areaId() == null) {
            throw new InvalidRequestException("La recepción requiere proveedor y área.");
        }
        if (!actor.areas().contains(request.areaId())) throw new ResourceNotFoundException(request.areaId());
        var proveedor = entidades.bloquear(Proveedor.class, request.proveedorId());
        if (!Boolean.TRUE.equals(proveedor.getActivo())) throw new ConflictException("El proveedor está inactivo.");
        var recepcion = new Recepcion();
        recepcion.setProveedor(proveedor);
        recepcion.setArea(entidades.referencia(Area.class, request.areaId()));
        recepcion.setReferenciaCompra(referencia(request.referenciaCompra(), "referencia de compra"));
        recepcion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        recepcion.setRecibidaEn(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        return respuesta(repository.saveAndFlush(recepcion));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN')")
    @Transactional(readOnly = true)
    public Page<RecepcionResponseDto> historicasSinArea(Pageable pageable) {
        return repository.findAll((r, q, c) -> c.isNull(r.get("area")), pageable).map(this::respuesta);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('ADMIN')")
    @Transactional
    public RecepcionResponseDto asignarAreaHistorica(UUID id, UUID areaId, JsonNode justificacion) {
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("ADMIN")) {
            throw new ForbiddenOperationException("Se requiere el rol de Administración vigente.");
        }
        if (areaId == null) throw new InvalidRequestException("Indique el área histórica de la recepción.");
        if (justificacion == null || !justificacion.isString()) {
            throw new InvalidRequestException("La justificación debe ser texto.");
        }
        String motivo = TextoVisible.exigir(texto(justificacion.asString()), "justificación");
        var recepcion = entidades.bloquear(Recepcion.class, id);
        UUID areaActual = entidades.id(recepcion.getArea());
        if (!areas.existsById(areaId)) throw new ResourceNotFoundException(areaId);
        if (!areaId.equals(areaActual) && recepcion.getReferenciaCompra() != null && recepcion.getProveedor() != null) {
            entidades.bloquear(Proveedor.class, entidades.id(recepcion.getProveedor()));
        }
        if (detalles.existenIntervencionesHistoricas(id)) {
            throw new ConflictException("La recepción incluye un movimiento asociado a una intervención que requiere revisión.");
        }
        var areasDocumentadas = new HashSet<>(detalles.areasDeOperacionesHistoricas(id));
        detalles.lotesDeRecepcion(id).stream()
                .map(loteId -> contextoCalidad.area(entidades.bloquear(Lote.class, loteId)))
                .filter(Objects::nonNull).forEach(areasDocumentadas::add);
        if (areasDocumentadas.stream().anyMatch(documentada -> !areaId.equals(documentada))) {
            throw new ConflictException("El área indicada contradice el ámbito de los lotes o movimientos registrados.");
        }
        if (areaId.equals(areaActual)) return respuesta(recepcion);
        if (areaActual != null && areasDocumentadas.isEmpty()) {
            throw new ConflictException("Para corregir un área ya asignada se necesita evidencia de un área distinta.");
        }
        if (areaActual != null && detalles.existsByRecepcion_IdAndClaveOperacionIsNotNull(id)) {
            throw new ConflictException("El área de una recepción con detalles nuevos queda fija.");
        }
        UUID[] justificadas = detalles.findByRecepcion_Id(id).stream()
                .filter(detalle -> TextoVisible.tieneContenido(detalle.getObservaciones()))
                .map(detalle -> detalle.getId()).toArray(UUID[]::new);
        if (!Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT recepcion_historica_compra_coherente(?, ?, ?)", Boolean.class, id, areaId,
                new SqlArrayValue("uuid", (Object[]) justificadas)))) {
            throw new ConflictException("La recepción histórica contradice los artículos, cantidades o referencias de la compra.");
        }
        var anterior = respuesta(recepcion);
        recepcion.setArea(entidades.referencia(Area.class, areaId));
        var resultado = respuesta(recepcion);
        String accion = areaActual == null ? "ASIGNAR_AREA_HISTORICA" : "RECTIFICAR_AREA_HISTORICA";
        auditoria.agregarAuditoria("recepciones", id, accion,
                json.valueToTree(anterior), json.valueToTree(resultado), motivo,
                entidades.referencia(Usuario.class, actor.usuarioId()));
        return resultado;
    }

    String referencia(String valor, String campo) {
        String limpia = texto(valor);
        return limpia == null ? null : TextoVisible.exigir(jdbc.queryForObject(
                "SELECT clave_referencia_recepcion(?)", String.class, limpia), campo);
    }

    static String texto(String valor) {
        if (valor == null || valor.isBlank()) return null;
        if (valor.indexOf(0) >= 0) throw new InvalidRequestException("El texto contiene un carácter inválido.");
        return valor.strip();
    }

    private RecepcionResponseDto respuesta(Recepcion recepcion) {
        return new RecepcionResponseDto(recepcion.getId(), entidades.id(recepcion.getProveedor()),
                recepcion.getReferenciaCompra(), entidades.id(recepcion.getResponsable()), recepcion.getRecibidaEn(),
                entidades.id(recepcion.getArea()));
    }

    @PreAuthorize("denyAll()")
    public RecepcionResponseDto update(UUID id, RecepcionRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }
}
