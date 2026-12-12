package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.CoberturaCapacitacion;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Personal;
import edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.TramoCobertura;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto.CapacitacionRequerida;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.PeriodoPersonal;
import edu.upb.optifacotry.repository.entity.Persona;
import edu.upb.optifacotry.repository.entity.PersonaCapacitacion;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository.AsignacionIntervalo;
import edu.upb.optifacotry.repository.repos.CapacitacionRepository;
import edu.upb.optifacotry.repository.repos.PeriodoPersonalRepository;
import edu.upb.optifacotry.repository.repos.PersonaCapacitacionRepository;
import edu.upb.optifacotry.repository.repos.PersonaRepository;
import edu.upb.optifacotry.service.CoberturaPersonal.Tramo;
import edu.upb.optifacotry.service.exception.ConflictException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto.EstadoCapacitacion.SIN_DATOS;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.CUBIERTO;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.FALTANTE;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadProgramacionResponseDto.Estado.NO_VERIFICADO;

@Component
class CoberturaPersonalProgramacion {

    private final PersonaRepository personas;
    private final PeriodoPersonalRepository periodos;
    private final AsignacionPersonalRepository asignaciones;
    private final PersonaCapacitacionRepository capacitaciones;
    private final CapacitacionRepository catalogoCapacitaciones;
    private final CapacitacionRequeridaLineaService requisitos;
    private final VigenciaCapacitacion vigencia;
    private final EntidadesJpa entidades;

    CoberturaPersonalProgramacion(PersonaRepository personas, PeriodoPersonalRepository periodos,
                                  AsignacionPersonalRepository asignaciones, PersonaCapacitacionRepository capacitaciones,
                                  CapacitacionRepository catalogoCapacitaciones,
                                  CapacitacionRequeridaLineaService requisitos, VigenciaCapacitacion vigencia,
                                  EntidadesJpa entidades) {
        this.personas = personas;
        this.periodos = periodos;
        this.asignaciones = asignaciones;
        this.capacitaciones = capacitaciones;
        this.catalogoCapacitaciones = catalogoCapacitaciones;
        this.requisitos = requisitos;
        this.vigencia = vigencia;
        this.entidades = entidades;
    }

    Personal evaluar(OrdenProduccion orden, Linea linea, IntervaloConsulta intervalo) {
        var config = requisitosVigentes(linea);
        if (config == null) {
            return new Personal(NO_VERIFICADO, linea.getDotacionMinima(), List.of(), List.of());
        }
        var filtro = PersonaRepository.visibles(Set.of(entidades.id(orden.getArea())))
                .and((raiz, consulta, criterio) -> criterio.isTrue(raiz.get("activo")));
        var ids = personas.findAll(filtro).stream()
                .map(Persona::getId).collect(Collectors.toSet());
        var horarios = horarios(ids, orden, linea, intervalo);
        var dotacion = evaluarTramos(intervalo, config.dotacionMinima(), horarios.values(), !ids.isEmpty());
        var cursos = evaluarCapacitaciones(config.capacitaciones(), horarios, intervalo);
        Estado estado = resumir(Stream.concat(Stream.of(resumirTramos(dotacion)), cursos.stream().map(CoberturaCapacitacion::estado)));
        return new Personal(estado, config.dotacionMinima(), dotacion, cursos);
    }

    private RequisitosPersonalResponseDto requisitosVigentes(Linea linea) {
        try {
            return requisitos.requisitos(linea, null);
        } catch (ConflictException e) {
            return null;
        }
    }

    private Map<UUID, Horario> horarios(Set<UUID> ids, OrdenProduccion orden, Linea linea, IntervaloConsulta intervalo) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        var periodosPorPersona = periodos.findAll(PeriodoPersonalRepository.solapadosDePersonas(
                        ids, intervalo.desdeExclusivo(), intervalo.hastaExclusivo()), Sort.by("inicio")).stream()
                .collect(Collectors.groupingBy(p -> entidades.id(p.getPersona())));
        var ocupacionesPorPersona = asignaciones.buscarEnPeriodo(ids, intervalo.desdeExclusivo(), intervalo.hastaExclusivo())
                .stream().filter(a -> !correspondeAProgramacion(a, orden, linea))
                .collect(Collectors.groupingBy(AsignacionIntervalo::getPersonaId));
        var resultado = new HashMap<UUID, Horario>();
        for (UUID persona : ids) {
            var bloqueados = new ArrayList<Tramo>();
            var disponibles = new ArrayList<Tramo>();
            for (var periodo : periodosPorPersona.getOrDefault(persona, List.of())) {
                agregarPeriodo(persona, periodo, disponibles, bloqueados);
            }
            for (var asignacion : ocupacionesPorPersona.getOrDefault(persona, List.of())) {
                bloqueados.add(new Tramo(persona, asignacion.getInicio(), asignacion.getFin()));
            }
            bloqueados.sort(Comparator.comparing(Tramo::inicio));
            var jornada = new Tramo(persona, intervalo.desde(), intervalo.hasta());
            resultado.put(persona, new Horario(CoberturaPersonal.disponiblesEn(jornada, disponibles, bloqueados),
                    CoberturaPersonal.disponiblesEn(jornada, List.of(jornada), bloqueados)));
        }
        return resultado;
    }

    private boolean correspondeAProgramacion(AsignacionIntervalo asignacion, OrdenProduccion orden, Linea linea) {
        if (asignacion.getOperacionOrdenId() == null) {
            return linea.getId().equals(asignacion.getLineaId());
        }
        return orden.getId().equals(asignacion.getOrdenId()) && linea.getId().equals(entidades.id(orden.getLinea()));
    }

    private void agregarPeriodo(UUID persona, PeriodoPersonal periodo, List<Tramo> disponibles, List<Tramo> bloqueados) {
        if (periodo.getTipo() == null || !periodo.getFin().isAfter(periodo.getInicio())) {
            return;
        }
        var tramo = new Tramo(persona, periodo.getInicio(), periodo.getFin());
        switch (periodo.getTipo().strip().toUpperCase(Locale.ROOT)) {
            case "TURNO", "DISPONIBILIDAD" -> disponibles.add(tramo);
            case "AUSENCIA" -> bloqueados.add(tramo);
            default -> { }
        }
    }

    private List<CoberturaCapacitacion> evaluarCapacitaciones(List<CapacitacionRequerida> requeridas,
            Map<UUID, Horario> horarios, IntervaloConsulta intervalo) {
        if (requeridas.isEmpty()) {
            return List.of();
        }
        var cursos = requeridas.stream().map(CapacitacionRequerida::capacitacionId).toList();
        var nombres = new HashMap<UUID, String>();
        catalogoCapacitaciones.findAllById(cursos).forEach(curso -> nombres.put(curso.getId(), curso.getNombre()));
        var registros = horarios.isEmpty() ? Map.<UUID, Map<UUID, List<PersonaCapacitacion>>>of()
                : capacitaciones.findAll((r, q, c) -> c.and(r.get("persona").get("id").in(horarios.keySet()),
                        r.get("capacitacion").get("id").in(cursos)), Sort.unsorted()).stream()
                .collect(Collectors.groupingBy(c -> entidades.id(c.getCapacitacion()),
                        Collectors.groupingBy(c -> entidades.id(c.getPersona()))));
        var fechas = vigencia.fechas(intervalo);
        return requeridas.stream().map(requisito -> {
            Map<UUID, List<PersonaCapacitacion>> porPersona = registros.getOrDefault(requisito.capacitacionId(), Map.of());
            var horariosCurso = horarios.entrySet().stream().map(e -> horarioConCapacitacion(e.getValue(),
                    porPersona.getOrDefault(e.getKey(), List.of()), intervalo, fechas)).toList();
            var tramos = evaluarTramos(intervalo, requisito.cantidadPersonas(), horariosCurso, !horarios.isEmpty());
            return new CoberturaCapacitacion(requisito.capacitacionId(), requisito.cantidadPersonas(),
                    resumirTramos(tramos), tramos, nombres.get(requisito.capacitacionId()));
        }).toList();
    }

    private Horario horarioConCapacitacion(Horario horario, List<PersonaCapacitacion> cursos,
                                           IntervaloConsulta intervalo, VigenciaCapacitacion.Fechas fechas) {
        var vigencias = cursos.stream().map(c -> vigencia.tramoVigente(c, intervalo, fechas))
                .filter(Objects::nonNull).toList();
        var cubiertos = intersectar(horario.confirmados(), vigencias);
        boolean faltanDatos = cursos.isEmpty() || cursos.stream().anyMatch(c -> vigencia.estado(c, fechas) == SIN_DATOS);
        return new Horario(cubiertos, faltanDatos ? horario.posibles() : intersectar(horario.posibles(), vigencias));
    }

    private List<Tramo> intersectar(List<Tramo> horario, List<IntervaloConsulta> vigencias) {
        return horario.stream().flatMap(tramo -> vigencias.stream().map(tramo::interseccion))
                .filter(Objects::nonNull).toList();
    }

    private List<TramoCobertura> evaluarTramos(IntervaloConsulta intervalo, Integer minimo,
                                             Collection<Horario> horarios, boolean hayPersonal) {
        var confirmados = CoberturaPersonal.conteos(intervalo, horarios.stream().flatMap(h -> h.confirmados().stream()).toList());
        var posibles = CoberturaPersonal.conteos(intervalo, horarios.stream().flatMap(h -> h.posibles().stream()).toList());
        var cortes = new TreeSet<>(confirmados.keySet());
        cortes.addAll(posibles.keySet());
        cortes.add(intervalo.hasta());
        var resultado = new ArrayList<TramoCobertura>();
        for (Instant inicio : cortes.headSet(intervalo.hasta())) {
            int verificados = confirmados.floorEntry(inicio).getValue();
            int maximo = posibles.floorEntry(inicio).getValue();
            Estado estado = NO_VERIFICADO;
            Integer faltantes = null;
            if (minimo != null && verificados >= minimo) {
                estado = CUBIERTO;
                faltantes = 0;
            } else if (minimo != null && hayPersonal && maximo < minimo) {
                estado = FALTANTE;
                faltantes = minimo - maximo;
            }
            resultado.add(new TramoCobertura(inicio, cortes.higher(inicio), verificados, faltantes, estado));
        }
        return List.copyOf(resultado);
    }

    private Estado resumirTramos(List<TramoCobertura> tramos) {
        return resumir(tramos.stream().map(TramoCobertura::estado));
    }

    private Estado resumir(Stream<Estado> estados) {
        return estados.max(Comparator.comparingInt(estado -> switch (estado) {
            case CUBIERTO -> 0;
            case NO_VERIFICADO -> 1;
            case FALTANTE -> 2;
        })).orElse(NO_VERIFICADO);
    }

    private record Horario(List<Tramo> confirmados, List<Tramo> posibles) {
    }
}
