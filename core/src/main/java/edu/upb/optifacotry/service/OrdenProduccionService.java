package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ConsultaOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.CrearOrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.OrdenProduccionRequestDto;
import edu.upb.optifacotry.repository.dto.request.OrdenProduccionRequestDto.CampoProgramacion;
import edu.upb.optifacotry.repository.dto.request.ReporteAvanceOrdenRequestDto;
import edu.upb.optifacotry.repository.dto.response.AvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.dto.response.AvanceOrdenResponseDto.EstadoAcumulado;
import edu.upb.optifacotry.repository.dto.response.LineasCompatiblesResponseDto;
import edu.upb.optifacotry.repository.dto.response.LineasCompatiblesResponseDto.EstadoCompatibilidad;
import edu.upb.optifacotry.repository.dto.response.LineasCompatiblesResponseDto.OpcionLinea;
import edu.upb.optifacotry.repository.dto.response.LineasCompatiblesResponseDto.Pagina;
import edu.upb.optifacotry.repository.dto.response.OrdenProduccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.ReporteAvanceOrdenResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OperacionOrden;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Producto;
import edu.upb.optifacotry.repository.entity.ReporteAvanceOrden;
import edu.upb.optifacotry.repository.entity.Turno;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.VersionProducto;
import edu.upb.optifacotry.repository.repos.AreaRepository;
import edu.upb.optifacotry.repository.repos.CorreccionProduccionRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OperacionOrdenRepository;
import edu.upb.optifacotry.repository.repos.OperacionProductoRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.RegistroProduccionRepository;
import edu.upb.optifacotry.repository.repos.ReporteAvanceOrdenRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class OrdenProduccionService {

    private static final String ESTADO_INICIAL = "BORRADOR";

    private final OrdenProduccionRepository repository;
    private final AreaRepository areas;
    private final RegistroProduccionRepository registros;
    private final ReporteAvanceOrdenRepository reportes;
    private final CorreccionProduccionRepository correcciones;
    private final OperacionOrdenRepository operaciones;
    private final LineaRepository lineas;
    private final OperacionProductoRepository operacionesProducto;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final CatalogoAvanceProduccion catalogo;

    public OrdenProduccionService(OrdenProduccionRepository repository,
                                  AreaRepository areas,
                                  RegistroProduccionRepository registros,
                                  ReporteAvanceOrdenRepository reportes,
                                  CorreccionProduccionRepository correcciones,
                                  OperacionOrdenRepository operaciones,
                                  LineaRepository lineas,
                                  OperacionProductoRepository operacionesProducto,
                                  PermisosService permisos,
                                  EntidadesJpa entidades,
                                  CatalogoAvanceProduccion catalogo) {
        this.repository = repository;
        this.areas = areas;
        this.registros = registros;
        this.reportes = reportes;
        this.correcciones = correcciones;
        this.operaciones = operaciones;
        this.lineas = lineas;
        this.operacionesProducto = operacionesProducto;
        this.permisos = permisos;
        this.entidades = entidades;
        this.catalogo = catalogo;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<OrdenProduccionResponseDto> findAll(ConsultaOrdenProduccionRequestDto consulta, Pageable pageable) {
        if (consulta.fechaObjetivoDesde() != null && consulta.fechaObjetivoHasta() != null
                && consulta.fechaObjetivoDesde().isAfter(consulta.fechaObjetivoHasta())) {
            throw new InvalidRequestException("La fecha objetivo desde debe ser anterior o igual a la fecha hasta.");
        }
        if (pageable.getSort().getOrderFor("id") == null) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), pageable.getSort().and(Sort.by("id")));
        }
        var areas = permisos.actorActual().areas();
        if (areas.isEmpty()) {
            return Page.empty(pageable);
        }
        var filtros = OrdenProduccionRepository.visibles(areas).and(OrdenProduccionRepository.coincidenCon(consulta));
        if (consulta.identificador() != null) {
            UUID id = resolverIdentificador(consulta.identificador(), areas);
            if (id == null) {
                return Page.empty(pageable);
            }
            filtros = filtros.and((orden, query, criterios) -> criterios.equal(orden.get("id"), id));
        }
        if (pageable.getOffset() > Integer.MAX_VALUE) {
            return new PageImpl<>(List.of(), pageable, repository.count(filtros));
        }
        return repository.findAll(filtros, pageable).map(this::toResponse);
    }

    private UUID resolverIdentificador(String identificador, Set<UUID> areas) {
        UUID uuid = null;
        if (identificador.length() == 36) {
            try {
                uuid = UUID.fromString(identificador);
            } catch (IllegalArgumentException ignored) {
                // Puede ser un código histórico con la misma longitud que un UUID.
            }
        }
        if (uuid != null && uuid.toString().equalsIgnoreCase(identificador)
                && repository.exists(filtroOrdenVisible(uuid, areas))) {
            return uuid;
        }
        var coincidencias = repository.buscarCodigoVisible(identificador, areas, PageRequest.ofSize(2));
        if (coincidencias.isEmpty()) {
            return null;
        }
        var primera = coincidencias.getFirst();
        if (coincidencias.size() == 1 || identificador.equals(primera.getCodigo())) {
            return primera.getId();
        }
        throw new ConflictException("El código coincide con varias órdenes. Usá el código con sus mayúsculas y minúsculas exactas o el UUID.");
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public OrdenProduccionResponseDto findById(UUID id) {
        return toResponse(ordenVisible(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LineasCompatiblesResponseDto obtenerLineasCompatibles(UUID id, Pageable pageable) {
        var orden = ordenVisible(id);
        UUID versionId = entidades.id(orden.getVersion());
        if (versionId == null) {
            return respuestaLineasCompatibles(null, EstadoCompatibilidad.SIN_VERSION, Page.empty(pageable));
        }
        if (!operacionesProducto.existsByVersion_Id(versionId)) {
            return respuestaLineasCompatibles(versionId, EstadoCompatibilidad.SIN_OPERACIONES, Page.empty(pageable));
        }
        var compatibles = lineas.findCompatiblesConVersion(entidades.id(orden.getArea()), versionId, pageable);
        var estado = compatibles.getTotalElements() == 0
                ? EstadoCompatibilidad.SIN_COBERTURA_COMPLETA : EstadoCompatibilidad.DISPONIBLE;
        return respuestaLineasCompatibles(versionId, estado, compatibles);
    }

    private LineasCompatiblesResponseDto respuestaLineasCompatibles(UUID versionId, EstadoCompatibilidad estado,
            Page<Linea> resultado) {
        var opciones = resultado.map(linea -> new OpcionLinea(linea.getId(), linea.getNombre(), linea.getUbicacion()));
        var pagina = new Pagina(resultado.getNumber(), resultado.getSize(),
                resultado.getTotalElements(), resultado.getTotalPages());
        return new LineasCompatiblesResponseDto(versionId, estado, opciones.getContent(), pagina);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AvanceOrdenResponseDto obtenerAvance(UUID id) {
        return obtenerAvance(ordenVisible(id));
    }

    AvanceOrdenResponseDto obtenerAvance(OrdenProduccion orden) {
        UUID origen = orden.getOperacionConsolidacionId();
        BigDecimal objetivo = orden.getCantidadObjetivo();
        if (origen == null) {
            return new AvanceOrdenResponseDto(null, EstadoAcumulado.SIN_OPERACION, 0, objetivo,
                    null, null, null, null, null, null);
        }
        var ultimo = reportes.findFirstByOrdenIdOrderByRevisionDesc(orden.getId()).orElse(null);
        if (ultimo == null) {
            return new AvanceOrdenResponseDto(origen, EstadoAcumulado.SIN_REPORTES, 0, objetivo,
                    null, null, null, null, null, null);
        }
        var vigente = reporteVigente(ultimo);
        BigDecimal faltantes = objetivo == null ? null : objetivo.subtract(vigente.aceptadas()).max(BigDecimal.ZERO);
        var estado = ultimo.isResultadoFinal() ? EstadoAcumulado.CONFIRMADO : EstadoAcumulado.PARCIAL;
        return new AvanceOrdenResponseDto(origen, estado, ultimo.getRevision(), objetivo,
                vigente.procesadas(), vigente.aceptadas(), vigente.rechazadas(), vigente.pendientes(), faltantes,
                vigente.ultimaCorreccionId());
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public Page<ReporteAvanceOrdenResponseDto> historialAvance(UUID id, Pageable pageable) {
        ordenVisible(id);
        return reportes.findByOrdenId(id, pageable).map(this::respuestaReporte);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION')")
    @Transactional
    public ReporteAvanceOrdenResponseDto registrarReporte(UUID id, ReporteAvanceOrdenRequestDto request) {
        var actor = permisos.actorActual();
        CantidadesProduccion.validar(request.procesadas(), "procesadas",
                request.aceptadas(), request.rechazadas(), request.pendientes());
        UUID origen = ordenVisible(id).getOperacionConsolidacionId();
        if (origen == null) {
            throw new ConflictException("La orden requiere una operación de consolidación.");
        }
        var operacion = entidades.bloquear(OperacionOrden.class, origen);
        var orden = entidades.bloquear(OrdenProduccion.class, id);
        entidades.refrescar(orden);
        verificarArea(actor.areas(), entidades.id(orden.getArea()));
        if (!origen.equals(orden.getOperacionConsolidacionId())) {
            throw new ConflictException("La operación de consolidación cambió. Consulte el avance vigente.");
        }

        var anterior = reportes.findByOrdenIdAndClaveOperacion(id, request.claveOperacion()).orElse(null);
        if (anterior != null) {
            validarReintento(anterior, request, actor.usuarioId());
            return respuestaReporte(anterior);
        }
        var ultimo = reportes.findFirstByOrdenIdOrderByRevisionDesc(id).orElse(null);
        long revision = ultimo == null ? 0 : ultimo.getRevision();
        if (request.revisionAnterior() != revision) {
            throw new ConflictException("La revisión del reporte cambió. Consulte el avance vigente.");
        }
        var vigente = ultimo == null ? null : reporteVigente(ultimo);
        UUID ultimaCorreccionId = vigente == null ? null : vigente.ultimaCorreccionId();
        if (!Objects.equals(request.ultimaCorreccionIdEsperada(), ultimaCorreccionId)) {
            throw new ConflictException("Cambió la corrección del reporte. Consulte el avance vigente.");
        }
        validarEstadoReporte(orden, vigente, request);
        catalogo.verificarParaAlta(operacion, orden);

        var reporte = new ReporteAvanceOrden();
        reporte.setOrdenId(id);
        reporte.setOperacionOrdenId(origen);
        reporte.setLineaId(entidades.id(orden.getLinea()));
        reporte.setTurnoId(request.turnoId());
        reporte.setRevision(revision + 1);
        reporte.setClaveOperacion(request.claveOperacion());
        reporte.setProcesadas(request.procesadas());
        reporte.setAceptadas(request.aceptadas());
        reporte.setRechazadas(request.rechazadas());
        reporte.setPendientes(request.pendientes());
        reporte.setResultadoFinal(request.resultadoFinal());
        reporte.setDescripcion(request.descripcion().strip());
        reporte.setResponsableId(actor.usuarioId());
        reporte.setRegistradoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        return respuestaReporte(reportes.saveAndFlush(reporte));
    }

    private ReporteVigente reporteVigente(ReporteAvanceOrden reporte) {
        var correccion = correcciones.findFirstByReporte_IdAndRevisionIsNotNullOrderByRevisionDesc(reporte.getId())
                .orElse(null);
        if (correccion == null) {
            return new ReporteVigente(reporte, null, reporte.getProcesadas(), reporte.getAceptadas(),
                    reporte.getRechazadas(), reporte.getPendientes());
        }
        var cantidades = correccion.getValoresNuevos();
        return new ReporteVigente(reporte, correccion.getId(), cantidades.get("procesadas").decimalValue(),
                cantidades.get("aceptadas").decimalValue(), cantidades.get("rechazadas").decimalValue(),
                cantidades.get("pendientes").decimalValue());
    }

    private void validarEstadoReporte(OrdenProduccion orden, ReporteVigente vigente,
                                      ReporteAvanceOrdenRequestDto request) {
        String estado = orden.getEstado();
        if (request.resultadoFinal()) {
            if (!"EN_PRODUCCION".equals(estado) && !"FINALIZADA".equals(estado)) {
                throw new ConflictException("Solo se puede confirmar el resultado de una orden en producción o finalizada.");
            }
            if (request.pendientes().signum() > 0) {
                throw new ConflictException("Se deben resolver las unidades pendientes antes de confirmar el resultado final.");
            }
        } else if (!"EN_PRODUCCION".equals(estado)) {
            throw new ConflictException("Solo se pueden registrar reportes parciales nuevos en una orden en producción.");
        }
        if (orden.getLinea() == null) {
            throw new ConflictException("La orden debe tener una línea asignada para reportar el avance.");
        }
        if (vigente != null && vigente.original().isResultadoFinal()) {
            throw new ConflictException("La orden ya tiene un resultado global confirmado.");
        }
        if (vigente != null && request.procesadas().compareTo(vigente.procesadas()) < 0) {
            throw new ConflictException("Las procesadas acumuladas no pueden ser menores que las del reporte vigente.");
        }
        if (vigente != null && request.rechazadas().compareTo(vigente.rechazadas()) < 0) {
            throw new ConflictException("Reducir los descartes registrados requiere una corrección.");
        }
    }

    private void validarReintento(ReporteAvanceOrden anterior, ReporteAvanceOrdenRequestDto request, UUID actorId) {
        if (!actorId.equals(anterior.getResponsableId())
                || request.revisionAnterior() != anterior.getRevision() - 1
                || !request.turnoId().equals(anterior.getTurnoId())
                || request.resultadoFinal() != anterior.isResultadoFinal()
                || !request.descripcion().strip().equals(anterior.getDescripcion())
                || request.procesadas().compareTo(anterior.getProcesadas()) != 0
                || request.aceptadas().compareTo(anterior.getAceptadas()) != 0
                || request.rechazadas().compareTo(anterior.getRechazadas()) != 0
                || request.pendientes().compareTo(anterior.getPendientes()) != 0) {
            throw new ConflictException("La clave de operación ya está en uso.");
        }
    }

    private ReporteAvanceOrdenResponseDto respuestaReporte(ReporteAvanceOrden reporte) {
        return new ReporteAvanceOrdenResponseDto(reporte.getId(), reporte.getRevision(), reporte.getOperacionOrdenId(),
                reporte.getLineaId(), reporte.getTurnoId(), reporte.getProcesadas(), reporte.getAceptadas(),
                reporte.getRechazadas(), reporte.getPendientes(), reporte.isResultadoFinal(), reporte.getDescripcion(),
                reporte.getResponsableId(), reporte.getRegistradoEn());
    }

    private record ReporteVigente(ReporteAvanceOrden original, UUID ultimaCorreccionId, BigDecimal procesadas,
                                  BigDecimal aceptadas, BigDecimal rechazadas, BigDecimal pendientes) {
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void configurarOperacionConsolidacion(UUID id, UUID operacionId) {
        if (!repository.exists(filtroOrdenVisible(id, permisos.actorActual().areas()))) {
            throw new ResourceNotFoundException(id);
        }
        // Mismo orden de bloqueo que en el alta de avances: primero la operación, después la orden.
        var operacion = operacionId == null ? null : entidades.bloquear(OperacionOrden.class, operacionId);
        var orden = entidades.bloquear(OrdenProduccion.class, id);
        verificarArea(permisos.actorActual().areas(), entidades.id(orden.getArea()));
        if (operacion != null && !id.equals(entidades.id(operacion.getOrden()))) {
            throw new InvalidRequestException("La operación de consolidación debe pertenecer a la orden.");
        }
        if (Objects.equals(operacionId, orden.getOperacionConsolidacionId())) {
            return;
        }
        if (reportes.existsByOrdenId(id)) {
            throw new ConflictException("La orden ya tiene reportes de avance registrados.");
        }
        orden.setOperacionConsolidacionId(operacionId);
    }

    OrdenProduccion ordenVisible(UUID id) {
        return repository.findOne(filtroOrdenVisible(id, permisos.actorActual().areas()))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    private Specification<OrdenProduccion> filtroOrdenVisible(UUID id, Set<UUID> areas) {
        var filtro = OrdenProduccionRepository.visibles(areas);
        return filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OrdenProduccionResponseDto create(CrearOrdenProduccionRequestDto request) {
        verificarArea(permisos.actorActual().areas(), request.areaId());
        var area = areas.findLockedById(request.areaId())
                .orElseThrow(() -> new ResourceNotFoundException(request.areaId()));
        if (!Boolean.TRUE.equals(area.getActivo())) {
            throw new InvalidRequestException("El área de producción debe estar activa.");
        }
        var version = versionActiva(request.versionId());
        var actor = permisos.actorActualParaEscritura();
        if (!actor.roles().contains("SUPERVISION_PRODUCCION")) {
            throw new ForbiddenOperationException("Se requiere Supervisión de Producción para crear una orden.");
        }
        verificarArea(actor.areas(), request.areaId());

        OrdenProduccion entidad = new OrdenProduccion();
        entidad.setArea(area);
        entidad.setVersion(version);
        entidad.setCantidadObjetivo(request.cantidadObjetivo());
        entidad.setFechaObjetivo(request.fechaObjetivo());
        entidad.setCodigo(String.format(Locale.ROOT, "OP-%06d", repository.siguienteNumeroCodigo()));
        entidad.setEstado(ESTADO_INICIAL);
        entidad.setCreadoPor(entidades.referencia(Usuario.class, actor.usuarioId()));
        entidad.setCreadoEn(Instant.now().truncatedTo(ChronoUnit.MICROS));
        return toResponse(repository.saveAndFlush(entidad));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public OrdenProduccionResponseDto update(UUID id, OrdenProduccionRequestDto request) {
        var actor = permisos.actorActual();
        OrdenProduccion entidad = entidades.bloquear(OrdenProduccion.class, id);
        UUID areaId = entidades.id(entidad.getArea());
        verificarArea(actor.areas(), areaId);
        verificarEdicionProgramacion(request, entidad);
        actualizarDatosEditables(request, entidad);
        UUID lineaId = request.getLineaId();
        if (lineaId != null && !lineaId.equals(entidades.id(entidad.getLinea()))) {
            entidad.setLinea(lineaParaArea(lineaId, areaId));
        }
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        OrdenProduccion entidad = entidades.bloquear(OrdenProduccion.class, id);
        verificarArea(actor.areas(), entidades.id(entidad.getArea()));
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarArea(Set<UUID> autorizadas, UUID areaId) {
        AmbitoAreas.verificar(autorizadas, () -> AmbitoAreas.presentes(areaId));
    }

    VersionProducto versionActiva(UUID versionId) {
        var version = entidades.bloquear(VersionProducto.class, versionId);
        UUID productoId = entidades.id(version.getProducto());
        if (productoId == null || !Boolean.TRUE.equals(entidades.bloquear(Producto.class, productoId).getActivo())) {
            throw new InvalidRequestException("La versión debe pertenecer a un producto activo.");
        }
        return version;
    }

    private Linea lineaParaArea(UUID lineaId, UUID areaId) {
        var linea = entidades.bloquear(Linea.class, lineaId);
        if (!areaId.equals(entidades.id(linea.getArea()))) {
            throw new ForbiddenOperationException("La línea debe pertenecer al área de la orden.");
        }
        RecursosActivos.verificarLineaActiva(linea);
        return linea;
    }

    private void verificarEdicionProgramacion(OrdenProduccionRequestDto request, OrdenProduccion orden) {
        boolean cambiaAutor = request.incluye(CampoProgramacion.PROGRAMADO_POR)
                && !Objects.equals(request.getProgramadoPor(), entidades.id(orden.getProgramadoPor()));
        boolean cambiaFecha = request.incluye(CampoProgramacion.PROGRAMADO_EN)
                && !Objects.equals(request.getProgramadoEn(), orden.getProgramadoEn());
        if (cambiaAutor || cambiaFecha) {
            throw new ConflictException("El responsable y la fecha de programación los registra el servidor.");
        }
        if (ESTADO_INICIAL.equals(orden.getEstado())) {
            return;
        }
        boolean cambiaLinea = request.getLineaId() != null && !request.getLineaId().equals(entidades.id(orden.getLinea()));
        boolean cambiaVersion = request.getVersionId() != null && !request.getVersionId().equals(entidades.id(orden.getVersion()));
        boolean cambiaTurno = request.incluye(CampoProgramacion.TURNO)
                && !Objects.equals(request.getTurnoId(), entidades.id(orden.getTurno()));
        boolean cambiaInicio = request.incluye(CampoProgramacion.INICIO)
                && !Objects.equals(request.getInicioProgramado(), orden.getInicioProgramado());
        boolean cambiaFin = request.incluye(CampoProgramacion.FIN)
                && !Objects.equals(request.getFinProgramado(), orden.getFinProgramado());
        if (cambiaLinea || cambiaVersion || cambiaTurno || cambiaInicio || cambiaFin) {
            throw new ConflictException("Los datos de una orden programada se modifican desde la programación.");
        }
    }

    private void actualizarDatosEditables(OrdenProduccionRequestDto request, OrdenProduccion entity) {
        if (request.getVersionId() != null && !request.getVersionId().equals(entidades.id(entity.getVersion()))) {
            if (reportes.existsByOrdenId(entity.getId()) || registros.existsByOperacionOrden_Orden_Id(entity.getId())) {
                throw new ConflictException("No se puede cambiar la versión del producto de una orden con avances registrados.");
            }
            if (operaciones.tieneOperacionesDeOtraVersion(entity.getId(), request.getVersionId())) {
                throw new ConflictException("La nueva versión no coincide con las operaciones de producto asignadas a la orden.");
            }
            entity.setVersion(versionActiva(request.getVersionId()));
        }
        if (request.getCantidadObjetivo() != null
                && (entity.getCantidadObjetivo() == null
                || request.getCantidadObjetivo().compareTo(entity.getCantidadObjetivo()) != 0)) {
            if (request.getCantidadObjetivo().signum() <= 0) {
                throw new InvalidRequestException("La cantidad objetivo debe ser mayor que cero.");
            }
            if (!ESTADO_INICIAL.equals(entity.getEstado()) && !"PROGRAMADA".equals(entity.getEstado())) {
                throw new ConflictException("La cantidad objetivo solo se puede cambiar antes de iniciar la producción.");
            }
            if (reportes.existsByOrdenId(entity.getId())) {
                throw new ConflictException("No se puede cambiar el objetivo de una orden con reportes de avance.");
            }
            entity.setCantidadObjetivo(request.getCantidadObjetivo());
        }
        if (request.getFechaObjetivo() != null) {
            entity.setFechaObjetivo(request.getFechaObjetivo());
        }
        if (request.incluye(CampoProgramacion.PRIORIDAD)) {
            entity.setPrioridad(request.getPrioridad());
        }
        if (request.incluye(CampoProgramacion.TURNO)) {
            entity.setTurno(entidades.referencia(Turno.class, request.getTurnoId()));
        }
        if (request.incluye(CampoProgramacion.INICIO)) {
            entity.setInicioProgramado(request.getInicioProgramado());
        }
        if (request.incluye(CampoProgramacion.FIN)) {
            entity.setFinProgramado(request.getFinProgramado());
        }
    }

    OrdenProduccionResponseDto toResponse(OrdenProduccion entity) {
        VersionProducto version = entity.getVersion();
        Producto producto = version == null ? null : version.getProducto();
        Linea linea = entity.getLinea();
        UUID areaId = entidades.id(entity.getArea());
        return new OrdenProduccionResponseDto(
            entity.getId(),
            entity.getCodigo(),
            entidades.id(version),
            entity.getCantidadObjetivo(),
            entity.getPrioridad(),
            entity.getFechaObjetivo(),
            entity.getEstado(),
            areaId,
            entidades.id(linea),
            entidades.id(entity.getTurno()),
            entity.getInicioProgramado(),
            entity.getFinProgramado(),
            entidades.id(entity.getProgramadoPor()),
            entity.getProgramadoEn(),
            entidades.id(entity.getCreadoPor()),
            entity.getCreadoEn(),
            producto == null ? null : producto.getNombre(),
            linea != null && areaId.equals(entidades.id(linea.getArea())) ? linea.getNombre() : null
        );
    }
}
