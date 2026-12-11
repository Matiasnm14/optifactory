package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CorreccionProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.CorreccionProduccionRequestDto.Cantidades;
import edu.upb.optifacotry.repository.dto.response.ContextoCorreccionProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.CorreccionProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.CorreccionProduccion;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.RegistroProduccion;
import edu.upb.optifacotry.repository.entity.ReporteAvanceOrden;
import edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.CorreccionProduccionRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReporteAvanceOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion.AVANCE_OPERACION;
import static edu.upb.optifacotry.repository.entity.TipoOrigenCorreccionProduccion.REPORTE_GLOBAL;

@Service
public class CorreccionProduccionService {

    private static final Set<String> ESTADOS_CORREGIBLES = Set.of(
            "BORRADOR", "PROGRAMADA", "EN_PRODUCCION", "PAUSADA", "FINALIZADA", "CERRADA");

    private final CorreccionProduccionRepository repository;
    private final RegistroProduccionRepository registros;
    private final ReporteAvanceOrdenRepository reportes;
    private final HabilitacionCorreccionCerradaService habilitaciones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JsonMapper json;

    public CorreccionProduccionService(CorreccionProduccionRepository repository,
                                       RegistroProduccionRepository registros,
                                       ReporteAvanceOrdenRepository reportes,
                                       HabilitacionCorreccionCerradaService habilitaciones,
                                       PermisosService permisos, EntidadesJpa entidades, JsonMapper json) {
        this.repository = repository;
        this.registros = registros;
        this.reportes = reportes;
        this.habilitaciones = habilitaciones;
        this.permisos = permisos;
        this.entidades = entidades;
        this.json = json;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<CorreccionProduccionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                CorreccionProduccionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public CorreccionProduccionResponseDto findById(UUID id) {
        var filtro = CorreccionProduccionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public ContextoCorreccionProduccionResponseDto contexto(TipoOrigenCorreccionProduccion tipo, UUID origenId) {
        Origen origen = resolverOrigen(tipo, origenId, permisos.actorActual().areas());
        var ultima = ultimaCorreccion(tipo, origenId);
        VersionProducto version = origen.orden().getVersion();
        String unidad = version == null || version.getProducto() == null ? null : version.getProducto().getUnidad();
        return new ContextoCorreccionProduccionResponseDto(tipo, origenId, origen.orden().getId(),
                origen.orden().getEstado(), unidad, cantidadesVigentes(origen, ultima), entidades.id(ultima));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public CorreccionProduccionResponseDto create(CorreccionProduccionRequestDto request) {
        Cantidades cantidades = request.cantidades();
        CantidadesProduccion.validar(cantidades.procesadas(), "procesadas", cantidades.aceptadas(),
                cantidades.rechazadas(), cantidades.pendientes());
        String motivo = request.motivo().strip();
        if (motivo.isEmpty() || motivo.indexOf(0) >= 0) {
            throw new InvalidRequestException("El motivo de la corrección no es válido.");
        }

        UUID origenId = request.origenId();
        Origen origen = resolverOrigen(request.tipoOrigen(), origenId, permisos.actorActual().areas());
        // Aplicar el mismo orden de bloqueo que el alta de avances y reportes.
        OperacionOrden operacion = entidades.bloquear(OperacionOrden.class, origen.operacionId());
        OrdenProduccion orden = entidades.bloquear(OrdenProduccion.class, origen.orden().getId());
        entidades.refrescar(operacion);
        entidades.refrescar(orden);
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("Se requiere el rol de Supervisión de Producción.");
        }
        UUID areaId = verificarArea(orden, actor.areas(), origenId);
        if (!orden.getId().equals(entidades.id(operacion.getOrden()))) {
            throw new ConflictException("La operación de origen no está vinculada a la orden.");
        }

        var existente = repository.findByClaveOperacion(request.claveOperacion()).orElse(null);
        if (existente != null) {
            verificarReintento(existente, request, motivo, actor.usuarioId());
            return toResponse(existente);
        }

        String estado = orden.getEstado();
        if (estado == null || !ESTADOS_CORREGIBLES.contains(estado)) {
            throw new ConflictException("El estado de la orden impide aplicar una nueva corrección.");
        }
        UUID habilitacionId = "CERRADA".equals(estado)
                ? habilitaciones.requerirVigente(actor.usuarioId(), areaId) : null;
        if (origen.reporte() != null) {
            validarReporteVigente(origen.reporte(), cantidades);
        }

        var ultima = ultimaCorreccion(request.tipoOrigen(), origenId);
        if (!Objects.equals(request.ultimaCorreccionIdEsperada(), entidades.id(ultima))) {
            throw new ConflictException("Cambió la revisión de la corrección. Consulte el contexto vigente.");
        }
        if (origen.registro() != null && registros.buscarCantidadPorcionRaiz(origenId)
                .filter(cantidadRaiz -> cantidadRaiz.compareTo(cantidades.procesadas()) != 0)
                .isPresent()) {
            throw new ConflictException("El total corregido debe coincidir con la cantidad de la porción raíz existente.");
        }

        var correccion = new CorreccionProduccion();
        correccion.setRegistro(origen.registro());
        correccion.setReporte(origen.reporte());
        correccion.setRevision(ultima == null ? 1L : ultima.getRevision() + 1);
        correccion.setCorreccionAnteriorId(entidades.id(ultima));
        correccion.setClaveOperacion(request.claveOperacion());
        correccion.setValoresAnteriores(cantidadesVigentes(origen, ultima));
        correccion.setValoresNuevos(json.valueToTree(cantidades));
        correccion.setMotivo(motivo);
        correccion.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        correccion.setCorregidoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        correccion.setHabilitacionId(habilitacionId);
        return toResponse(repository.saveAndFlush(correccion));
    }

    @PreAuthorize("denyAll()")
    public CorreccionProduccionResponseDto update(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private Origen resolverOrigen(TipoOrigenCorreccionProduccion tipo, UUID origenId, Set<UUID> areas) {
        if (tipo == REPORTE_GLOBAL) {
            var reporte = reportes.findById(origenId).orElseThrow(() -> new ResourceNotFoundException(origenId));
            var orden = reporte.getOrden();
            verificarArea(orden, areas, origenId);
            return new Origen(orden, reporte.getOperacionOrdenId(), null, reporte);
        }
        var registro = registros.findById(origenId).orElseThrow(() -> new ResourceNotFoundException(origenId));
        var operacion = registro.getOperacionOrden();
        var orden = operacion == null ? null : operacion.getOrden();
        if (orden == null && registro.getLinea() != null) {
            UUID areaHistorica = entidades.id(registro.getLinea().getArea());
            if (areaHistorica != null && areas.contains(areaHistorica)) {
                throw new ConflictException("El avance histórico requiere un vínculo identificable con la orden.");
            }
        }
        verificarArea(orden, areas, origenId);
        return new Origen(orden, entidades.id(operacion), registro, null);
    }

    private UUID verificarArea(OrdenProduccion orden, Set<UUID> areas, UUID origenId) {
        UUID areaId = orden == null ? null : entidades.id(orden.getArea());
        if (areaId == null || !areas.contains(areaId)) {
            throw new ResourceNotFoundException(origenId);
        }
        return areaId;
    }

    private CorreccionProduccion ultimaCorreccion(TipoOrigenCorreccionProduccion tipo, UUID origenId) {
        return (tipo == AVANCE_OPERACION
                ? repository.findFirstByRegistro_IdAndRevisionIsNotNullOrderByRevisionDesc(origenId)
                : repository.findFirstByReporte_IdAndRevisionIsNotNullOrderByRevisionDesc(origenId)).orElse(null);
    }

    private JsonNode cantidadesVigentes(Origen origen, CorreccionProduccion ultima) {
        if (ultima != null) {
            return ultima.getValoresNuevos();
        }
        if (origen.registro() != null) {
            var registro = origen.registro();
            return json.valueToTree(new Cantidades(registro.getTotal(), registro.getAceptadas(),
                    registro.getRechazadas(), registro.getPendientes()));
        }
        var reporte = origen.reporte();
        return json.valueToTree(new Cantidades(reporte.getProcesadas(), reporte.getAceptadas(),
                reporte.getRechazadas(), reporte.getPendientes()));
    }

    private void validarReporteVigente(ReporteAvanceOrden reporte, Cantidades cantidades) {
        var ultimo = reportes.findFirstByOrdenIdOrderByRevisionDesc(reporte.getOrdenId()).orElseThrow();
        if (!ultimo.getId().equals(reporte.getId())) {
            throw new ConflictException("La corrección requiere el reporte global vigente de la orden.");
        }
        if (reporte.isResultadoFinal() && cantidades.pendientes().signum() != 0) {
            throw new InvalidRequestException("La corrección de un reporte final requiere cero pendientes.");
        }
    }

    private void verificarReintento(CorreccionProduccion existente, CorreccionProduccionRequestDto solicitud,
                                    String motivo, UUID actorId) {
        UUID origenGuardado = solicitud.tipoOrigen() == AVANCE_OPERACION
                ? entidades.id(existente.getRegistro()) : entidades.id(existente.getReporte());
        var guardadas = existente.getValoresNuevos();
        var cantidades = solicitud.cantidades();
        if (!solicitud.origenId().equals(origenGuardado)
                || !actorId.equals(entidades.id(existente.getResponsable()))
                || !Objects.equals(solicitud.ultimaCorreccionIdEsperada(), existente.getCorreccionAnteriorId())
                || !motivo.equals(existente.getMotivo())
                || guardadas.get("procesadas").decimalValue().compareTo(cantidades.procesadas()) != 0
                || guardadas.get("aceptadas").decimalValue().compareTo(cantidades.aceptadas()) != 0
                || guardadas.get("rechazadas").decimalValue().compareTo(cantidades.rechazadas()) != 0
                || guardadas.get("pendientes").decimalValue().compareTo(cantidades.pendientes()) != 0) {
            throw new ConflictException("La clave de operación ya corresponde a otro envío.");
        }
    }

    private CorreccionProduccionResponseDto toResponse(CorreccionProduccion entity) {
        UUID registroId = entidades.id(entity.getRegistro());
        UUID reporteId = entidades.id(entity.getReporte());
        TipoOrigenCorreccionProduccion tipo = registroId != null ? AVANCE_OPERACION
                : reporteId != null ? REPORTE_GLOBAL : null;
        return new CorreccionProduccionResponseDto(
            entity.getId(),
            registroId,
            entity.getValoresAnteriores(),
            entity.getValoresNuevos(),
            entity.getMotivo(),
            entidades.id(entity.getResponsable()),
            entity.getCorregidoEn(),
            tipo,
            registroId != null ? registroId : reporteId,
            reporteId,
            entity.getRevision(),
            entity.getCorreccionAnteriorId(),
            entity.getHabilitacionId()
        );
    }

    private record Origen(OrdenProduccion orden, UUID operacionId, RegistroProduccion registro,
                          ReporteAvanceOrden reporte) {
    }
}
