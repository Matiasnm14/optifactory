package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ParadaRequestDto;
import edu.upb.optifacotry.repository.dto.request.ReanudacionParadaRequestDto;
import edu.upb.optifacotry.repository.dto.request.CambioCausaParadaRequestDto;
import edu.upb.optifacotry.repository.dto.response.ParadaResponseDto;
import edu.upb.optifacotry.repository.entity.CausaParada;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Parada;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.entity.HistorialCausaParada;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.repository.repos.HistorialCausaParadaRepository;
import edu.upb.optifacotry.repository.repos.CausaParadaRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

@Service
public class ParadaService {

    private final ParadaRepository repository;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final HistorialCausaParadaRepository historial;
    private final CausaParadaRepository causas;
    private final GeneracionAlerta alertas;

    public ParadaService(ParadaRepository repository, PermisosService permisos, EntidadesJpa entidades,
                         HistorialCausaParadaRepository historial, CausaParadaRepository causas,
                         GeneracionAlerta alertas) {
        this.repository = repository;
        this.permisos = permisos;
        this.entidades = entidades;
        this.historial = historial;
        this.causas = causas;
        this.alertas = alertas;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<ParadaResponseDto> findAll(Pageable pageable) {
        return repository.findAll(
                ParadaRepository.visibles(permisos.actorActual().areas()), pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION', 'MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public ParadaResponseDto findById(UUID id) {
        var filtro = ParadaRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('OPERACION', 'SUPERVISION_PRODUCCION')")
    @Transactional
    public ParadaResponseDto create(ParadaRequestDto request) {
        var actor = permisos.actorActual();
        if (request.fin() != null) {
            throw new InvalidRequestException("Una parada nueva debe registrarse activa, sin fecha de fin.");
        }
        Parada entidad = new Parada();
        applyRequest(request, entidad);
        verificarContexto(entidad, actor.areas(), true);
        validarDatosObligatorios(request);
        entidad.setDescripcion(request.descripcion().strip());
        entidad.setCreadoPor(entidades.referencia(Usuario.class, actor.usuarioId()));
        var guardada = repository.saveAndFlush(entidad);
        entidades.refrescar(guardada);
        alertas.registrarParada(guardada);
        return toResponse(guardada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public ParadaResponseDto update(UUID id, ParadaRequestDto request) {
        var actor = permisos.actorActual();
        Parada entidad = entidades.bloquear(Parada.class, id);
        verificarAreas(entidad, actor.areas());
        validarDatosObligatorios(request);
        if (!java.util.Objects.equals(request.fin(), entidad.getFin())) {
            throw new InvalidRequestException("La fecha de fin no se puede cambiar mediante esta operación.");
        }
        if (!Objects.equals(request.causaId(), entidades.id(entidad.getCausa()))) {
            throw new InvalidRequestException("La causa debe cambiarse mediante la operación de causa.");
        }
        if (entidad.getFin() != null && (request.inicio() == null || request.inicio().isAfter(entidad.getFin()))) {
            throw new InvalidRequestException("El inicio debe ser anterior o igual al fin.");
        }
        boolean cambiaAsignacion = !Objects.equals(request.maquinaId(), entidades.id(entidad.getMaquina()))
                || !Objects.equals(request.lineaId(), entidades.id(entidad.getLinea()));
        applyRequest(request, entidad);
        entidad.setDescripcion(request.descripcion().strip());
        verificarContexto(entidad, actor.areas(), cambiaAsignacion);
        repository.flush();
        entidades.refrescar(entidad);
        return toResponse(entidad);
    }

    private void validarDatosObligatorios(ParadaRequestDto request) {
        if (request.maquinaId() == null || request.inicio() == null
                || request.descripcion() == null || request.descripcion().isBlank()) {
            throw new InvalidRequestException("La parada requiere máquina, inicio y descripción.");
        }
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public ParadaResponseDto reanudar(UUID id, ReanudacionParadaRequestDto request) {
        var actor = permisos.actorActual();
        Parada parada = entidades.bloquear(Parada.class, id);
        verificarAreas(parada, actor.areas());
        if (parada.getFin() != null) {
            throw new ConflictException("La parada ya fue reanudada.");
        }
        if (request.fin() == null || parada.getInicio() == null || request.fin().isBefore(parada.getInicio())) {
            throw new InvalidRequestException("El fin debe ser posterior o igual al inicio de la parada.");
        }
        parada.setFin(request.fin());
        repository.flush();
        return toResponse(parada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public ParadaResponseDto cambiarCausa(UUID id, CambioCausaParadaRequestDto request) {
        var actor = permisos.actorActual();
        Parada parada = entidades.bloquear(Parada.class, id);
        verificarAreas(parada, actor.areas());
        if (request.causaId() == null) {
            throw new InvalidRequestException("Debe indicarse la causa confirmada.");
        }
        CausaParada nueva = causas.findById(request.causaId())
                .orElseThrow(() -> new ResourceNotFoundException(request.causaId()));
        if (!Boolean.TRUE.equals(nueva.getActivo())) {
            throw new InvalidRequestException("La causa debe estar activa.");
        }
        HistorialCausaParada cambio = new HistorialCausaParada();
        cambio.setParada(parada);
        cambio.setCausaAnterior(parada.getCausa());
        cambio.setCausaNueva(nueva);
        cambio.setMotivo(request.motivo() == null ? null : request.motivo().strip());
        cambio.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        cambio.setCambiadoEn(Instant.now());
        parada.setCausa(nueva);
        historial.saveAndFlush(cambio);
        return toResponse(parada);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
    @Transactional
    public void delete(UUID id) {
        var actor = permisos.actorActual();
        Parada entidad = entidades.bloquear(Parada.class, id);
        verificarAreas(entidad, actor.areas());
        repository.delete(entidad);
        repository.flush();
    }

    private void verificarAreas(Parada entidad, Set<UUID> areas) {
        verificarContexto(entidad, areas, false);
    }

    private void verificarContexto(Parada entidad, Set<UUID> areas, boolean validarAsignacion) {
        var maquina = entidad.getMaquina();
        var linea = entidad.getLinea();
        boolean comprobarLineaMaquina = validarAsignacion && maquina != null && linea != null;
        AmbitoAreas.verificar(areas, () -> {
            if (comprobarLineaMaquina) {
                // Comparte el bloqueo de la máquina con los traslados entre líneas.
                entidades.refrescarParaLectura(maquina);
            }
            var areaLinea = linea == null ? null : linea.getArea();
            var lineaMaquina = maquina == null ? null : maquina.getLinea();
            var areaLineaMaquina = lineaMaquina == null ? null : lineaMaquina.getArea();
            var orden = entidad.getOrden();
            var areaOrden = orden == null ? null : orden.getArea();
            var lineaOrden = orden == null ? null : orden.getLinea();
            var areaLineaOrden = lineaOrden == null ? null : lineaOrden.getArea();
            return AmbitoAreas.presentes(
                    entidades.id(areaLinea),
                    entidades.id(areaLineaMaquina),
                    entidades.id(areaOrden),
                    entidades.id(areaLineaOrden));
        });
        if (comprobarLineaMaquina && maquina.getLinea() != null
                && !entidades.id(linea).equals(entidades.id(maquina.getLinea()))) {
            throw new InvalidRequestException("La línea de la parada debe coincidir con la línea asignada a la máquina.");
        }
    }

    private void applyRequest(ParadaRequestDto request, Parada entity) {
        entity.setMaquina(entidades.referencia(Maquina.class, request.maquinaId()));
        entity.setLinea(entidades.referencia(Linea.class, request.lineaId()));
        entity.setOrden(entidades.referencia(OrdenProduccion.class, request.ordenId()));
        entity.setCausa(entidades.referencia(CausaParada.class, request.causaId()));
        entity.setInicio(request.inicio());
        entity.setFin(request.fin());
        entity.setDescripcion(request.descripcion());
    }

    private ParadaResponseDto toResponse(Parada entity) {
        return new ParadaResponseDto(
            entity.getId(),
            entidades.id(entity.getMaquina()),
            entidades.id(entity.getLinea()),
            entidades.id(entity.getOrden()),
            entidades.id(entity.getCausa()),
            entity.getInicio(),
            entity.getFin(),
            entity.getDescripcion(),
            entidades.id(entity.getCreadoPor()),
            entity.getFin() == null,
            entity.getInicio() == null || entity.getFin() == null ? null
                    : Duration.between(entity.getInicio(), entity.getFin()).getSeconds()
        );
    }
}
