package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RegistroProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.response.RegistroProduccionResponseDto;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.entity.RegistroProduccion;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class RegistroProduccionService {

    private static final int MAX_DIGITOS_ENTEROS_NUMERIC = 131_072;
    private static final int MAX_DIGITOS_DECIMALES_NUMERIC = 16_383;
    private static final Set<String> ESTADOS_SIN_ALTAS = Set.of("FINALIZADA", "CERRADA", "CANCELADA");

    private final RegistroProduccionRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public RegistroProduccionService(RegistroProduccionRepository repository,
                                     PermisosService permisos,
                                     EntidadesJpa entidades) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<RegistroProduccionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                RegistroProduccionRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public RegistroProduccionResponseDto findById(UUID id) {
        var filtro = RegistroProduccionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION')")
    @Transactional
    public RegistroProduccionResponseDto create(RegistroProduccionRequestDto request) {
        var actor = permisos.actorActual();
        var operacion = entidades.bloquear(OperacionOrden.class, request.operacionOrdenId());
        UUID ordenId = entidades.id(operacion.getOrden());
        if (ordenId == null) {
            throw new ConflictException("La operación requiere una orden de producción.");
        }
        var orden = entidades.bloquear(OrdenProduccion.class, ordenId);
        AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(entidades.id(orden.getArea())));
        validarCantidades(request);
        // El bloqueo de la operación serializa los reintentos. La clave única también protege entre operaciones.
        var anterior = repository.findByClaveOperacion(request.claveOperacion());
        if (anterior.isPresent()) {
            return responderReintento(anterior.get(), request, actor.usuarioId());
        }
        if (orden.getEstado() != null && ESTADOS_SIN_ALTAS.contains(orden.getEstado())) {
            throw new ConflictException("El estado de la orden no admite nuevos avances de producción.");
        }
        UUID lineaId = entidades.id(orden.getLinea());
        if (lineaId == null) {
            throw new ConflictException("La orden debe tener una línea asignada para registrar el avance.");
        }
        if (request.lineaId() != null && !lineaId.equals(request.lineaId())) {
            throw new InvalidRequestException("La línea indicada no coincide con la línea de la orden.");
        }
        verificarCatalogoParaAlta(operacion, orden);
        RegistroProduccion entidad = new RegistroProduccion();
        entidad.setOperacionOrden(operacion);
        entidad.setLinea(orden.getLinea());
        entidad.setTurno(entidades.referencia(Turno.class, request.turnoId()));
        entidad.setTotal(request.total());
        entidad.setAceptadas(request.aceptadas());
        entidad.setRechazadas(request.rechazadas());
        entidad.setPendientes(request.pendientes());
        entidad.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setRegistradoEn(Instant.now());
        entidad.setClaveOperacion(request.claveOperacion());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        return toResponse(guardada);
    }

    private void verificarCatalogoParaAlta(OperacionOrden operacion, OrdenProduccion orden) {
        var operacionProducto = operacion.getOperacionProducto();
        if (operacionProducto == null) {
            throw new ConflictException("La operación de la orden debe estar vinculada a una operación del producto.");
        }
        UUID versionId = entidades.id(orden.getVersion());
        if (versionId == null || !versionId.equals(entidades.id(operacionProducto.getVersion()))) {
            throw new ConflictException("La operación del producto debe pertenecer a la versión de la orden.");
        }

        // Serializa el primer avance con los cambios de producto y de unidad del catálogo.
        var version = entidades.bloquear(VersionProducto.class, versionId);
        UUID productoId = entidades.id(version.getProducto());
        if (productoId == null) {
            throw new ConflictException("La versión de la orden debe estar vinculada a un producto.");
        }
        String unidad = entidades.bloquear(Producto.class, productoId).getUnidad();
        if (unidad == null || unidad.isBlank()) {
            throw new ConflictException("El producto debe tener una unidad para registrar el avance.");
        }
    }

    private RegistroProduccionResponseDto responderReintento(RegistroProduccion anterior,
            RegistroProduccionRequestDto request, UUID usuarioId) {
        if (!request.operacionOrdenId().equals(entidades.id(anterior.getOperacionOrden()))
                || !usuarioId.equals(entidades.id(anterior.getResponsable()))
                || !request.turnoId().equals(entidades.id(anterior.getTurno()))
                || (request.lineaId() != null && !request.lineaId().equals(entidades.id(anterior.getLinea())))
                || !mismaCantidad(request.total(), anterior.getTotal())
                || !mismaCantidad(request.aceptadas(), anterior.getAceptadas())
                || !mismaCantidad(request.rechazadas(), anterior.getRechazadas())
                || !mismaCantidad(request.pendientes(), anterior.getPendientes())) {
            throw new ConflictException("La clave de operación ya está en uso.");
        }
        return toResponse(anterior);
    }

    private static boolean mismaCantidad(BigDecimal solicitada, BigDecimal registrada) {
        return registrada != null && solicitada.compareTo(registrada) == 0;
    }

    @PreAuthorize("denyAll()")
    public RegistroProduccionResponseDto update(UUID id, RegistroProduccionRequestDto request) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    @PreAuthorize("denyAll()")
    public void delete(UUID id) {
        throw new ForbiddenOperationException("La cuenta no tiene permiso para esta operación.");
    }

    private static void validarCantidades(RegistroProduccionRequestDto request) {
        validarCantidad(request.total(), "total");
        validarCantidad(request.aceptadas(), "aceptadas");
        validarCantidad(request.rechazadas(), "rechazadas");
        validarCantidad(request.pendientes(), "pendientes");

        BigDecimal suma = request.aceptadas().add(request.rechazadas()).add(request.pendientes());
        if (request.total().compareTo(suma) != 0) {
            throw new InvalidRequestException("El total procesado debe ser igual a la suma de aceptadas, rechazadas y pendientes.");
        }
    }

    private static void validarCantidad(BigDecimal cantidad, String campo) {
        if (cantidad == null) {
            throw new InvalidRequestException("La cantidad '" + campo + "' es obligatoria.");
        }
        if (cantidad.signum() < 0) {
            throw new InvalidRequestException("La cantidad '" + campo + "' no puede ser negativa.");
        }
        // Límites de NUMERIC sin precisión declarada en PostgreSQL.
        if (cantidad.scale() > MAX_DIGITOS_DECIMALES_NUMERIC
                || (long) cantidad.precision() - cantidad.scale() > MAX_DIGITOS_ENTEROS_NUMERIC) {
            throw new InvalidRequestException("La cantidad '" + campo + "' excede el rango decimal admitido.");
        }
    }

    private RegistroProduccionResponseDto toResponse(RegistroProduccion entity) {
        return new RegistroProduccionResponseDto(
            entity.getId(),
            entidades.id(entity.getOperacionOrden()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getTurno()),
            entity.getTotal(),
            entity.getAceptadas(),
            entity.getRechazadas(),
            entity.getPendientes(),
            entidades.id(entity.getResponsable()),
            entity.getRegistradoEn(),
            entity.getClaveOperacion()
        );
    }
}
