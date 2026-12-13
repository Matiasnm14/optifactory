package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompletarRevisionPreventivaRequestDto;
import edu.upb.optifacotry.repository.dto.request.VentanaPreventivaRequestDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionPreventivaResponseDto;
import edu.upb.optifacotry.repository.dto.response.PlanPreventivoNoVerificableDto;
import edu.upb.optifacotry.repository.dto.response.RevisionPreventivaResponseDto;
import edu.upb.optifacotry.repository.dto.response.VentanaMantenimientoDto;
import edu.upb.optifacotry.repository.entity.Intervencion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.PlanPreventivo;
import edu.upb.optifacotry.repository.entity.RevisionPreventiva;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.LecturaContadorRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.PlanPreventivoRepository;
import edu.upb.optifacotry.repository.repos.RevisionPreventivaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ForbiddenOperationException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class RevisionPreventivaService {

    private static final Set<String> ESTADOS_ABIERTOS = Set.of("PENDIENTE", "PROGRAMADA");
    private static final Set<String> ESTADOS_CONOCIDOS = Set.of("PENDIENTE", "PROGRAMADA", "COMPLETADA");
    private static final String COMPLETADA = "COMPLETADA";

    private final RevisionPreventivaRepository repository;
    private final PlanPreventivoRepository planes;
    private final LecturaContadorRepository lecturas;
    private final OrdenProduccionRepository ordenes;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public RevisionPreventivaService(RevisionPreventivaRepository repository,
                                     PlanPreventivoRepository planes,
                                     LecturaContadorRepository lecturas,
                                     OrdenProduccionRepository ordenes,
                                     PermisosService permisos,
                                     EntidadesJpa entidades) {
        this.repository = repository;
        this.planes = planes;
        this.lecturas = lecturas;
        this.ordenes = ordenes;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public Page<RevisionPreventivaResponseDto> findAll(String estado, UUID maquinaId, Pageable pageable) {
        var filtro = RevisionPreventivaRepository.visibles(permisos.actorActual().areas());
        if (estado != null && !estado.isBlank()) {
            String normalizado = estado.strip().toUpperCase(Locale.ROOT);
            if (!ESTADOS_CONOCIDOS.contains(normalizado)) {
                throw new InvalidRequestException("El estado debe ser PENDIENTE, PROGRAMADA o COMPLETADA.");
            }
            filtro = filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("estado"), normalizado));
        }
        if (maquinaId != null) {
            filtro = filtro.and((raiz, consulta, criterios) ->
                    criterios.equal(raiz.get("maquina").get("id"), maquinaId));
        }
        return repository.findAll(filtro, pageable).map(this::toResponse);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional(readOnly = true)
    public RevisionPreventivaResponseDto findById(UUID id) {
        var filtro = RevisionPreventivaRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    /**
     * Evalúa los planes activos visibles y genera como máximo una revisión abierta por plan.
     * La clave de vencimiento es determinista para no duplicar revisiones de un mismo vencimiento.
     */
    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public EvaluacionPreventivaResponseDto evaluar(UUID maquinaId) {
        var actor = permisos.actorActual();
        Specification<PlanPreventivo> filtro = PlanPreventivoRepository.visibles(actor.areas())
                .and((raiz, consulta, criterios) -> criterios.isTrue(raiz.get("activo")));
        if (maquinaId != null) {
            filtro = filtro.and((raiz, consulta, criterios) ->
                    criterios.equal(raiz.get("maquina").get("id"), maquinaId));
        }

        List<PlanPreventivo> visibles = planes.findAll(filtro, Sort.by("id"));
        List<RevisionPreventivaResponseDto> generadas = new ArrayList<>();
        List<PlanPreventivoNoVerificableDto> noVerificables = new ArrayList<>();
        Instant ahora = Instant.now();
        int existentes = 0;

        for (PlanPreventivo visible : visibles) {
            PlanPreventivo plan = entidades.bloquear(PlanPreventivo.class, visible.getId());
            if (!Boolean.TRUE.equals(plan.getActivo())) {
                continue;
            }
            verificarAreasDePlan(plan, actor.areas());
            var maquina = plan.getMaquina();
            if (repository.existsByPlan_IdAndMaquina_IdAndEstadoIn(
                    plan.getId(), entidades.id(maquina), ESTADOS_ABIERTOS)) {
                existentes++;
                continue;
            }

            String tipo = plan.getTipoVencimiento() == null
                    ? "" : plan.getTipoVencimiento().strip().toUpperCase(Locale.ROOT);
            String clave;
            Instant vencimientoEn = null;
            BigDecimal lecturaObjetivo = null;

            if ("FECHA".equals(tipo)) {
                if (plan.getFechaBase() == null || plan.getFrecuenciaTiempo() == null
                        || plan.getFrecuenciaTiempo().isBlank()
                        || !planes.frecuenciaTiempoValida(plan.getFrecuenciaTiempo())) {
                    noVerificables.add(noVerificable(plan,
                            "El plan no tiene fecha base o frecuencia válida; no se pudo verificar el vencimiento."));
                    continue;
                }
                var vencimientos = planes.vencimientosPorFecha(plan.getId(), ahora);
                if (vencimientos.isEmpty()) {
                    continue;
                }
                vencimientoEn = Instant.parse(vencimientos.getLast());
                clave = "FECHA:" + vencimientoEn;
            } else if ("CONTADOR".equals(tipo)) {
                if (plan.getContador() == null || plan.getContador().isBlank()
                        || plan.getFrecuenciaUso() == null || plan.getFrecuenciaUso().signum() <= 0
                        || plan.getLecturaBase() == null) {
                    noVerificables.add(noVerificable(plan,
                            "El plan no tiene contador, frecuencia o lectura base válida; no se pudo verificar el vencimiento."));
                    continue;
                }
                var ultima = lecturas.ultimas(maquina.getId(), plan.getContador(), PageRequest.of(0, 1))
                        .stream().filter(lectura -> lectura.getValor() != null).findFirst().orElse(null);
                if (ultima == null) {
                    noVerificables.add(noVerificable(plan,
                            "No hay lectura del contador '" + plan.getContador()
                                    + "'; no se pudo verificar el vencimiento."));
                    continue;
                }
                BigDecimal umbral = plan.getLecturaBase().add(plan.getFrecuenciaUso());
                if (ultima.getValor().compareTo(umbral) < 0) {
                    continue;
                }
                BigDecimal intervalos = ultima.getValor().subtract(plan.getLecturaBase())
                        .divide(plan.getFrecuenciaUso(), 0, RoundingMode.FLOOR);
                lecturaObjetivo = plan.getLecturaBase()
                        .add(plan.getFrecuenciaUso().multiply(intervalos));
                clave = "CONTADOR:" + lecturaObjetivo.stripTrailingZeros().toPlainString();
            } else {
                noVerificables.add(noVerificable(plan,
                        "El tipo de vencimiento del plan no es válido; no se pudo verificar el vencimiento."));
                continue;
            }

            if (repository.findByPlan_IdAndMaquina_IdAndClaveVencimiento(
                    plan.getId(), entidades.id(maquina), clave).isPresent()) {
                existentes++;
                continue;
            }

            RevisionPreventiva revision = new RevisionPreventiva();
            revision.setPlan(plan);
            revision.setMaquina(maquina);
            revision.setClaveVencimiento(clave);
            revision.setEstado("PENDIENTE");
            revision.setVencimientoEn(vencimientoEn);
            revision.setLecturaObjetivo(lecturaObjetivo);
            revision.setVentanaConfirmada(Boolean.FALSE);
            generadas.add(toResponse(repository.save(revision)));
        }

        return new EvaluacionPreventivaResponseDto(generadas.size(), existentes, generadas, noVerificables);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public RevisionPreventivaResponseDto registrarVentana(UUID id, VentanaPreventivaRequestDto request) {
        var actor = permisos.actorActual();
        RevisionPreventiva revision = entidades.bloquear(RevisionPreventiva.class, id);
        verificarAreas(revision, actor.areas());
        if (COMPLETADA.equals(revision.getEstado())) {
            throw new ConflictException("La revisión ya fue completada.");
        }
        if (request == null || request.inicioIndisponibilidad() == null || request.finIndisponibilidad() == null) {
            throw new InvalidRequestException("La ventana requiere inicio y fin, con el fin posterior al inicio.");
        }
        Instant inicio = request.inicioIndisponibilidad().truncatedTo(ChronoUnit.MICROS);
        Instant fin = request.finIndisponibilidad().truncatedTo(ChronoUnit.MICROS);
        var intervalo = new IntervaloConsulta(inicio, fin);
        UUID maquinaId = entidades.id(maquinaDe(revision));
        if (maquinaId == null) {
            throw new ConflictException("La revisión requiere una máquina para registrar la ventana.");
        }
        var maquina = entidades.bloquear(Maquina.class, maquinaId);
        entidades.refrescar(maquina);
        UUID lineaId = entidades.id(maquina.getLinea());
        if (lineaId == null) {
            throw new ConflictException("La máquina debe estar asignada a una línea para registrar la ventana.");
        }
        // Producción toma el mismo bloqueo antes de comprobar ventanas y confirmar una orden.
        var linea = entidades.bloquear(Linea.class, lineaId);
        entidades.refrescar(linea);
        var vigente = permisos.actorActualParaEscritura();
        if (!vigente.roles().contains("MANTENIMIENTO") && !vigente.roles().contains("RESPONSABLE_MANTENIMIENTO")) {
            throw new ForbiddenOperationException("Se requiere un rol de Mantenimiento vigente.");
        }
        verificarAreas(revision, vigente.areas());
        if (!vigente.areas().contains(entidades.id(linea.getArea()))) {
            throw new ResourceNotFoundException(id);
        }
        if (Boolean.TRUE.equals(revision.getVentanaConfirmada()) && inicio.equals(revision.getInicioIndisponibilidad())
                && fin.equals(revision.getFinIndisponibilidad())) {
            return toResponse(revision);
        }
        if (Boolean.TRUE.equals(maquina.getActivo())) {
            var ocupanLinea = OrdenProduccionRepository.ocupanLinea(entidades.id(linea.getArea()), lineaId);
            var conflictos = OrdenProduccionRepository.solapanProgramacion(intervalo.desde(), intervalo.hasta())
                    .or(OrdenProduccionRepository.tienenProgramacionIncierta(intervalo.desde(), intervalo.hasta()));
            if (ordenes.exists(ocupanLinea.and(conflictos))) {
                throw new ConflictException("La ventana interfiere con una orden vigente o con un período sin verificar. Coordiná la reprogramación antes de guardar.");
            }
        }
        revision.setInicioIndisponibilidad(inicio);
        revision.setFinIndisponibilidad(fin);
        revision.setVentanaConfirmada(Boolean.TRUE);
        revision.setEstado("PROGRAMADA");
        repository.flush();
        entidades.refrescar(revision);
        return toResponse(revision);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO')")
    @Transactional
    public RevisionPreventivaResponseDto completar(UUID id, CompletarRevisionPreventivaRequestDto request) {
        var actor = permisos.actorActual();
        RevisionPreventiva revision = entidades.bloquear(RevisionPreventiva.class, id);
        verificarAreas(revision, actor.areas());
        if (COMPLETADA.equals(revision.getEstado())) {
            throw new ConflictException("La revisión ya fue completada.");
        }
        if (request == null || request.resultado() == null || request.resultado().isBlank()) {
            throw new InvalidRequestException("La revisión requiere un resultado.");
        }

        Intervencion intervencion = null;
        if (request.intervencionId() != null) {
            intervencion = entidades.bloquear(Intervencion.class, request.intervencionId());
            var maquinaRevision = maquinaDe(revision);
            if (intervencion.getMaquina() == null || maquinaRevision == null
                    || !entidades.id(intervencion.getMaquina()).equals(entidades.id(maquinaRevision))) {
                throw new InvalidRequestException("La intervención debe pertenecer a la máquina del plan.");
            }
        }

        revision.setIntervencion(intervencion);
        revision.setResultado(request.resultado().strip());
        revision.setCompletadaEn(Instant.now());
        revision.setResponsable(entidades.referencia(Usuario.class, actor.usuarioId()));
        revision.setEstado(COMPLETADA);
        repository.flush();
        entidades.refrescar(revision);
        return toResponse(revision);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('MANTENIMIENTO', 'RESPONSABLE_MANTENIMIENTO', 'SUPERVISION_PRODUCCION')")
    @Transactional(readOnly = true)
    public List<VentanaMantenimientoDto> ventanas(Instant desde, Instant hasta) {
        if (desde == null || hasta == null || !hasta.isAfter(desde)) {
            throw new InvalidRequestException("La consulta de ventanas requiere desde y hasta, con hasta posterior a desde.");
        }
        var filtro = RevisionPreventivaRepository.visibles(permisos.actorActual().areas())
                .and(RevisionPreventivaRepository.ventanasConfirmadas(desde, hasta));
        return repository.findAll(filtro, Sort.by("inicioIndisponibilidad")).stream()
                .map(this::toVentana)
                .toList();
    }

    private PlanPreventivoNoVerificableDto noVerificable(PlanPreventivo plan, String motivo) {
        var maquina = plan.getMaquina();
        return new PlanPreventivoNoVerificableDto(
                plan.getId(),
                entidades.id(maquina),
                maquina == null ? null : maquina.getCodigo(),
                maquina == null ? null : maquina.getNombre(),
                plan.getContador(),
                motivo);
    }

    private VentanaMantenimientoDto toVentana(RevisionPreventiva revision) {
        var plan = revision.getPlan();
        var maquina = maquinaDe(revision);
        return new VentanaMantenimientoDto(
                revision.getId(),
                entidades.id(plan),
                entidades.id(maquina),
                maquina == null ? null : maquina.getCodigo(),
                maquina == null ? null : maquina.getNombre(),
                plan == null ? null : plan.getActividades(),
                revision.getEstado(),
                revision.getInicioIndisponibilidad(),
                revision.getFinIndisponibilidad());
    }

    private void verificarAreasDePlan(PlanPreventivo plan, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var maquina = plan.getMaquina();
            var linea = maquina == null ? null : maquina.getLinea();
            var area = linea == null ? null : linea.getArea();
            return AmbitoAreas.presentes(entidades.id(area));
        });
    }

    private void verificarAreas(RevisionPreventiva entidad, Set<UUID> areas) {
        AmbitoAreas.verificar(areas, () -> {
            var maquinaRevision = maquinaDe(entidad);
            var lineaMaquinaRevision = maquinaRevision == null ? null : maquinaRevision.getLinea();
            var areaLineaMaquinaRevision = lineaMaquinaRevision == null ? null : lineaMaquinaRevision.getArea();
            var intervencion = entidad.getIntervencion();
            var maquinaIntervencion = intervencion == null ? null : intervencion.getMaquina();
            var lineaMaquinaIntervencion = maquinaIntervencion == null ? null : maquinaIntervencion.getLinea();
            var areaLineaMaquinaIntervencion = lineaMaquinaIntervencion == null
                    ? null : lineaMaquinaIntervencion.getArea();
            return AmbitoAreas.presentes(
                    entidades.id(areaLineaMaquinaRevision),
                    entidades.id(areaLineaMaquinaIntervencion));
        });
    }

    private Maquina maquinaDe(RevisionPreventiva revision) {
        if (revision.getMaquina() != null) {
            return revision.getMaquina();
        }
        var plan = revision.getPlan();
        return plan == null ? null : plan.getMaquina();
    }

    private RevisionPreventivaResponseDto toResponse(RevisionPreventiva entity) {
        var plan = entity.getPlan();
        var maquina = maquinaDe(entity);
        return new RevisionPreventivaResponseDto(
                entity.getId(),
                entidades.id(plan),
                entidades.id(maquina),
                maquina == null ? null : maquina.getCodigo(),
                maquina == null ? null : maquina.getNombre(),
                entity.getClaveVencimiento(),
                entity.getEstado(),
                plan == null ? null : plan.getActividades(),
                entity.getVencimientoEn(),
                entity.getLecturaObjetivo(),
                entidades.id(entity.getIntervencion()),
                entity.getInicioIndisponibilidad(),
                entity.getFinIndisponibilidad(),
                entity.getVentanaConfirmada(),
                entity.getResultado(),
                entity.getCompletadaEn(),
                entidades.id(entity.getResponsable()));
    }
}
