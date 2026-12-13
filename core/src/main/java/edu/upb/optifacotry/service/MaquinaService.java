package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.MaquinaRequestDto;
import edu.upb.optifacotry.repository.dto.request.MaquinaUpdateDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaResponseDto;
import edu.upb.optifacotry.repository.dto.response.FichaMaquinaResponseDto;
import edu.upb.optifacotry.repository.dto.response.DocumentoMaquinaResponseDto;
import edu.upb.optifacotry.repository.dto.response.RecursoCompatibleResponseDto;
import edu.upb.optifacotry.repository.dto.response.EstadoOperativoResponseDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteParadaDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteIntervencionDto;
import edu.upb.optifacotry.repository.dto.response.AntecedenteRevisionPreventivaDto;
import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.repository.repos.DocumentoMaquinaRepository;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.repository.repos.EstadoOperativoRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.repository.repos.IntervencionRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.RevisionPreventivaRepository;
import jakarta.persistence.criteria.JoinType;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.UUID;

@Service
public class MaquinaService {

    private final MaquinaRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final AuditoriaCambioService auditoria;
    private final JsonMapper json;
    private final DocumentoMaquinaRepository documentos;
    private final RecursoCompatibleRepository recursos;
    private final EstadoOperativoRepository estados;
    private final ParadaRepository paradas;
    private final IntervencionRepository intervenciones;
    private final RevisionPreventivaRepository revisionesPreventivas;
    private final CoberturaOrdenesVigentes cobertura;
    private final LineaRepository lineas;

    public MaquinaService(MaquinaRepository repository, PermisosService permisos, EntidadesJpa entidades,
                         AuditoriaCambioService auditoria, JsonMapper json,
                         DocumentoMaquinaRepository documentos, RecursoCompatibleRepository recursos,
                         EstadoOperativoRepository estados, ParadaRepository paradas,
                         IntervencionRepository intervenciones,
                         RevisionPreventivaRepository revisionesPreventivas,
                         CoberturaOrdenesVigentes cobertura, LineaRepository lineas) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.auditoria = auditoria;
        this.json = json;
        this.documentos = documentos;
        this.recursos = recursos;
        this.estados = estados;
        this.paradas = paradas;
        this.intervenciones = intervenciones;
        this.revisionesPreventivas = revisionesPreventivas;
        this.cobertura = cobertura;
        this.lineas = lineas;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<MaquinaResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                MaquinaRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<MaquinaResponseDto> buscar(String texto, Pageable pageable) {
        var filtro = MaquinaRepository.visibles(permisos.actorActual().areas());
        if (texto != null && !texto.isBlank()) filtro = filtro.and(MaquinaRepository.buscar(texto.strip()));
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public FichaMaquinaResponseDto ficha(UUID id) {
        var actor = permisos.actorActual();
        var filtro = MaquinaRepository.visibles(actor.areas());
        Maquina maquina = repository.findOne(filtro.and((r, q, c) -> c.equal(r.get("id"), id)))
                .orElseThrow(() -> new ResourceNotFoundException(id));
        var docs = documentos.findAll(DocumentoMaquinaRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("maquina").get("id"), id))).stream()
                .map(d -> new DocumentoMaquinaResponseDto(d.getId(), id, d.getNombre(), d.getArchivo())).toList();
        boolean autorizado = actor.roles().contains("OPERACION") || actor.roles().contains("SUPERVISION_PRODUCCION");
        var capacidades = autorizado ? recursos.findAll(RecursoCompatibleRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("maquina").get("id"), id))).stream()
                .map(r -> new RecursoCompatibleResponseDto(r.getId(), entidades.id(r.getOperacion()),
                        entidades.id(r.getLinea()), id, r.getCapacidadCantidad(), r.getCapacidadUnidad(),
                        r.getCapacidadPeriodoSegundos())).toList() : null;
        var linea = maquina.getLinea();
        var ultimoEstado = estados.ultimoEstadoDeMaquina(id)
                .map(e -> new EstadoOperativoResponseDto(e.getId(), entidades.id(e.getLinea()),
                        id, e.getEstado(), e.getTipoFuente(), entidades.id(e.getMensaje()),
                        entidades.id(e.getResponsable()), e.getOrigenEn(), e.getRecibidoEn())).orElse(null);
        return new FichaMaquinaResponseDto(toResponse(maquina), linea == null ? null : linea.getNombre(),
                linea == null ? null : entidades.id(linea.getArea()), ultimoEstado, docs, autorizado, capacidades);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public MaquinaResponseDto findById(UUID id) {
        var filtro = MaquinaRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<AntecedenteParadaDto> antecedentesParadas(UUID id, Pageable pageable) {
        var actor = permisos.actorActual();
        comprobarMaquinaVisible(id, actor.areas());
        return paradas.findAll(ParadaRepository.visibles(actor.areas())
                .and((r, q, c) -> c.equal(r.get("maquina").get("id"), id)), pageable)
                .map(p -> new AntecedenteParadaDto(p.getId(), p.getInicio(), p.getFin(), p.getDescripcion(),
                        entidades.id(p.getCausa()), p.getCausa() == null ? null : p.getCausa().getNombre()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<AntecedenteIntervencionDto> antecedentesIntervenciones(UUID id, Pageable pageable) {
        var actor = permisos.actorActual();
        comprobarMaquinaVisible(id, actor.areas());
        return intervenciones.findAll(IntervencionRepository.visibles(actor.areas()).and((r, q, c) -> {
            var solicitud = r.join("solicitud", JoinType.LEFT);
            var parada = solicitud.join("parada", JoinType.LEFT);
            return c.or(c.equal(r.join("maquina", JoinType.LEFT).get("id"), id),
                    c.equal(solicitud.join("maquina", JoinType.LEFT).get("id"), id),
                    c.equal(parada.join("maquina", JoinType.LEFT).get("id"), id));
        }), pageable).map(i -> new AntecedenteIntervencionDto(i.getId(), entidades.id(i.getSolicitud()),
                i.getEstado(), i.getDiagnostico(), i.getActividades(), i.getResultado(), i.getVerificacion(),
                i.getInicioIndisponibilidad(), i.getFinIndisponibilidad()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<AntecedenteRevisionPreventivaDto> antecedentesRevisionesPreventivas(UUID id, Pageable pageable) {
        var actor = permisos.actorActual();
        comprobarMaquinaVisible(id, actor.areas());
        return revisionesPreventivas.findAll(
                RevisionPreventivaRepository.visibles(actor.areas())
                        .and((r, q, c) -> c.equal(r.get("maquina").get("id"), id)),
                pageable).map(r -> new AntecedenteRevisionPreventivaDto(
                        r.getId(),
                        entidades.id(r.getPlan()),
                        r.getClaveVencimiento(),
                        r.getEstado(),
                        r.getPlan() == null ? null : r.getPlan().getActividades(),
                        r.getVencimientoEn(),
                        r.getLecturaObjetivo(),
                        entidades.id(r.getIntervencion()),
                        r.getInicioIndisponibilidad(),
                        r.getFinIndisponibilidad(),
                        r.getVentanaConfirmada(),
                        r.getResultado(),
                        r.getCompletadaEn(),
                        entidades.id(r.getResponsable())));
    }

    private void comprobarMaquinaVisible(UUID id, Set<UUID> areas) {
        if (!repository.exists(MaquinaRepository.visibles(areas).and((r, q, c) -> c.equal(r.get("id"), id)))) {
            throw new ResourceNotFoundException(id);
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public MaquinaResponseDto create(MaquinaRequestDto request) {
        var actor = permisos.actorActual();
        Maquina entidad = new Maquina();
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        var respuesta = toResponse(guardada);
        validarAsignacion(respuesta);
        verificarAreas(guardada, actor.areas());
        auditoria.agregarAuditoria("maquinas", guardada.getId(), "CREAR", null,
                json.valueToTree(respuesta), null, entidades.referencia(Usuario.class, actor.usuarioId()));
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MaquinaResponseDto update(UUID id, MaquinaRequestDto request) {
        var actor = permisos.actorActual();
        Maquina entidad = entidades.bloquear(Maquina.class, id);
        verificarAreas(entidad, actor.areas());
        var anterior = toResponse(entidad);
        UUID origen = anterior.lineaId();
        UUID destino = request.lineaId();
        boolean cambiaLinea = !Objects.equals(origen, destino);
        Boolean activo = request.activo() == null ? anterior.activo() : request.activo();
        boolean retiraCobertura = origen != null && Boolean.TRUE.equals(anterior.activo())
                && (cambiaLinea || !Boolean.TRUE.equals(activo));
        boolean incorporaMaquinaActiva = Boolean.TRUE.equals(activo)
                && (cambiaLinea || !Boolean.TRUE.equals(anterior.activo()));
        boolean validaDestino = destino != null && (cambiaLinea || incorporaMaquinaActiva);
        List<CoberturaOrdenesVigentes.Asignacion> asignaciones = List.of();
        if (retiraCobertura || validaDestino) {
            var bloqueadas = cobertura.bloquearLineas(retiraCobertura ? origen : null, validaDestino ? destino : null);
            actor = permisos.actorActualParaEscritura();
            if (!actor.roles().contains("RESPONSABLE_MANTENIMIENTO")) {
                throw new ForbiddenOperationException("Se requiere el rol vigente de Responsable de Mantenimiento.");
            }
            verificarAreas(entidad, actor.areas());
            if (validaDestino) {
                Linea linea = bloqueadas.get(destino);
                UUID areaDestino = entidades.id(linea.getArea());
                AmbitoAreas.verificar(actor.areas(), () -> AmbitoAreas.presentes(areaDestino));
                if (Boolean.FALSE.equals(activo)) {
                    throw new ConflictException("No se puede asignar una máquina desactivada a una línea.");
                }
                RecursosActivos.verificarLineaActiva(linea);
                if (incorporaMaquinaActiva && revisionesPreventivas.interfiereConOrdenVigente(id, destino, areaDestino,
                        OrdenProduccionRepository.ESTADOS_OCUPACION)) {
                    throw new ConflictException("La máquina tiene una ventana de mantenimiento que interfiere con una orden vigente de la línea.");
                }
            }
            if (retiraCobertura) {
                asignaciones = cobertura.enLinea(bloqueadas.get(origen));
            }
        }
        applyRequest(request, entidad);
        verificarAreas(entidad, actor.areas());
        repository.flush();
        cobertura.verificar(asignaciones);
        entidades.refrescar(entidad);
        var respuesta = toResponse(entidad);
        auditoria.agregarAuditoria("maquinas", id, "ACTUALIZAR", json.valueToTree(anterior),
                json.valueToTree(respuesta), null, entidades.referencia(Usuario.class, actor.usuarioId()));
        return respuesta;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        Maquina entidad = entidades.bloquear(Maquina.class, id);
        verificarAreas(entidad, actor.areas());
        var anterior = toResponse(entidad);
        repository.delete(entidad);
        repository.flush();
        auditoria.agregarAuditoria("maquinas", id, "ELIMINAR", json.valueToTree(anterior),
                null, null, entidades.referencia(Usuario.class, actor.usuarioId()));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public ResponseEntity<?> crearMaquinaSinLinea(MaquinaRequestDto request) {
        create(new MaquinaRequestDto(request.codigo(), null, null, request.nombre(), request.ubicacion(),
                null, null, request.activo()));
        return ResponseEntity.ok().build();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResponseEntity<?> updateData(MaquinaUpdateDto request) {
        Maquina actual;
        try {
            actual = entidades.bloquear(Maquina.class, request.id());
        } catch (ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
        verificarAreas(actual, permisos.actorActual().areas());
        UUID lineaId = entidades.id(actual.getLinea());
        if (request.idLine() != null && lineas.existsById(request.idLine())) {
            lineaId = request.idLine();
        }
        update(request.id(), datosActualizados(actual, lineaId, request.ubicacion()));
        return ResponseEntity.ok().build();
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public ResponseEntity<?> asignarUbicacion(UUID id, String ubicacion) {
        Maquina actual;
        try {
            actual = entidades.bloquear(Maquina.class, id);
        } catch (ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
        verificarAreas(actual, permisos.actorActual().areas());
        update(id, datosActualizados(actual, entidades.id(actual.getLinea()), ubicacion));
        return ResponseEntity.ok().build();
    }

    private MaquinaRequestDto datosActualizados(Maquina actual, UUID lineaId, String ubicacion) {
        return new MaquinaRequestDto(actual.getCodigo(), lineaId, entidades.id(actual.getFuente()),
                actual.getNombre(), ubicacion, actual.getCaracteristicas(), actual.getIdentificadorExterno(),
                actual.getActivo());
    }

    private void validarAsignacion(MaquinaResponseDto maquina) {
        if (maquina.lineaId() == null) {
            return;
        }
        if (Boolean.FALSE.equals(maquina.activo())) {
            throw new ConflictException("No se puede asignar una máquina desactivada a una línea.");
        }
        RecursosActivos.verificarLinea(entidades, maquina.lineaId());
    }

    private void verificarAreas(Maquina entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var linea = entidad.getLinea();
            var areaLinea = linea == null ? null : linea.getArea();
            return AmbitoAreas.presentes(entidades.id(areaLinea));
        });
    }

    private void applyRequest(MaquinaRequestDto request, Maquina entity) {
        entity.setCodigo(request.codigo());
        entity.setLinea(entidades.referencia(Linea.class, request.lineaId()));
        entity.setFuente(entidades.referencia(FuenteIntegracion.class, request.fuenteId()));
        entity.setNombre(request.nombre());
        entity.setUbicacion(request.ubicacion());
        entity.setCaracteristicas(request.caracteristicas());
        entity.setIdentificadorExterno(request.identificadorExterno());
        if (request.activo() != null) {
            entity.setActivo(request.activo());
        }
    }

    private MaquinaResponseDto toResponse(Maquina entity) {
        return new MaquinaResponseDto(
            entity.getId(),
            entity.getCodigo(),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getFuente()),
            entity.getNombre(),
            entity.getUbicacion(),
            entity.getCaracteristicas(),
            entity.getIdentificadorExterno(),
            entity.getActivo()
        );
    }
}
