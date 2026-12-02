package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto;
import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto.Codigo;
import edu.upb.optifacotry.repository.dto.response.ConflictosAsignacionPersonalResponseDto.Hallazgo;
import edu.upb.optifacotry.repository.dto.response.RequisitosPersonalResponseDto.CapacitacionRequerida;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Persona;
import edu.upb.optifacotry.repository.entity.PersonaCapacitacion;
import edu.upb.optifacotry.repository.repos.AsignacionPersonalRepository;
import edu.upb.optifacotry.repository.repos.PeriodoPersonalRepository;
import edu.upb.optifacotry.repository.repos.PersonaCapacitacionRepository;
import edu.upb.optifacotry.service.CoberturaPersonal.Tramo;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto.EstadoCapacitacion.VENCE_DURANTE_INTERVALO;
import static edu.upb.optifacotry.repository.dto.response.DisponibilidadPersonalResponseDto.EstadoCapacitacion.VENCIDA;

@Component
class ConflictosAsignacionPersonal {

    private final PeriodoPersonalRepository periodos;
    private final AsignacionPersonalRepository asignaciones;
    private final PersonaCapacitacionRepository capacitaciones;
    private final CapacitacionRequeridaLineaService requisitos;
    private final VigenciaCapacitacion vigencia;
    private final EntidadesJpa entidades;

    ConflictosAsignacionPersonal(PeriodoPersonalRepository periodos, AsignacionPersonalRepository asignaciones,
                                PersonaCapacitacionRepository capacitaciones, CapacitacionRequeridaLineaService requisitos,
                                VigenciaCapacitacion vigencia, EntidadesJpa entidades) {
        this.periodos = periodos;
        this.asignaciones = asignaciones;
        this.capacitaciones = capacitaciones;
        this.requisitos = requisitos;
        this.vigencia = vigencia;
        this.entidades = entidades;
    }

    ConflictosAsignacionPersonalResponseDto evaluar(Persona persona, Linea linea, IntervaloConsulta intervalo) {
        var fechas = vigencia.fechas(intervalo);
        var bloqueos = new ArrayList<Hallazgo>();
        var advertencias = new ArrayList<Hallazgo>();
        if (!Boolean.TRUE.equals(persona.getActivo())) {
            bloqueos.add(hallazgo(Codigo.PERSONA_INACTIVA, "La persona debe estar activa."));
        }
        if (Boolean.FALSE.equals(linea.getActivo())) {
            bloqueos.add(hallazgo(Codigo.LINEA_INACTIVA, "La línea está inactiva."));
        }
        UUID personaId = persona.getId();
        var configuracion = requisitos.consultarPorLinea(linea.getId());
        var registradas = dotacionRegistrada(linea.getId(), intervalo);
        var horarios = consultarHorarios(personaId, registradas, intervalo);
        var horarioPersona = horarios.getOrDefault(personaId, Horario.VACIO);
        verificarHorario(personaId, intervalo, horarioPersona, bloqueos);

        var dotacion = new ArrayList<Tramo>();
        for (Tramo tramo : registradas) {
            dotacion.addAll(horarios.getOrDefault(tramo.personaId(), Horario.VACIO).cobertura(tramo));
        }
        Tramo nuevaAsignacion = new Tramo(personaId, intervalo.desde(), intervalo.hasta());
        if (Boolean.TRUE.equals(persona.getActivo())) {
            dotacion.addAll(horarioPersona.cobertura(nuevaAsignacion));
        }
        if (configuracion.dotacionMinima() != null && configuracion.dotacionMinima() > 0) {
            int cubiertos = CoberturaPersonal.minima(intervalo, dotacion);
            if (cubiertos < configuracion.dotacionMinima()) {
                advertencias.add(new Hallazgo(Codigo.DOTACION_INSUFICIENTE,
                        "La dotación simultánea queda por debajo del mínimo de la línea.",
                        null, configuracion.dotacionMinima(), cubiertos));
            }
        }

        var vigencias = vigenciasPorCapacitacion(configuracion.capacitaciones(), dotacion, personaId);
        for (var requisito : configuracion.capacitaciones()) {
            verificarCapacitacion(requisito, vigencias.getOrDefault(requisito.capacitacionId(), List.of()),
                    dotacion, nuevaAsignacion, intervalo, fechas, bloqueos, advertencias);
        }
        return new ConflictosAsignacionPersonalResponseDto(bloqueos.isEmpty(),
                List.copyOf(bloqueos), List.copyOf(advertencias));
    }

    private void verificarHorario(UUID personaId, IntervaloConsulta intervalo, Horario horario, List<Hallazgo> bloqueos) {
        // Se detectan también asignaciones ajenas al área sin devolver datos de esas asignaciones.
        if (asignaciones.exists(AsignacionPersonalRepository.solapadas(personaId, intervalo.desde(), intervalo.hasta()))) {
            bloqueos.add(hallazgo(Codigo.ASIGNACION_SOLAPADA, "La persona ya tiene una asignación en el intervalo."));
        }
        if (!horario.ausencias().isEmpty()) {
            bloqueos.add(hallazgo(Codigo.AUSENCIA, "Hay una ausencia que se solapa con el intervalo."));
        }
        if (CoberturaPersonal.minima(intervalo, horario.disponibles()) == 0) {
            bloqueos.add(hallazgo(Codigo.HORARIO_INCOMPATIBLE,
                    "Los turnos y períodos de disponibilidad no cubren todo el intervalo."));
        }
    }

    private List<Tramo> dotacionRegistrada(UUID lineaId, IntervaloConsulta intervalo) {
        // La línea ya está autorizada. Se usan todas sus asignaciones para calcular los totales.
        var filtro = AsignacionPersonalRepository.dotacionDeLinea(lineaId, intervalo.desde(), intervalo.hasta());
        return asignaciones.findAll(filtro).stream().map(asignacion ->
                new Tramo(entidades.id(asignacion.getPersona()), asignacion.getInicio(), asignacion.getFin())).toList();
    }

    private Map<UUID, Horario> consultarHorarios(UUID personaId, List<Tramo> dotacion, IntervaloConsulta intervalo) {
        var personas = new HashSet<UUID>();
        personas.add(personaId);
        dotacion.forEach(tramo -> personas.add(tramo.personaId()));
        var horarios = new HashMap<UUID, Horario>();
        var filtro = PeriodoPersonalRepository.solapadosDePersonas(personas, intervalo.desde(), intervalo.hasta());
        for (var periodo : periodos.findAll(filtro, Sort.by("inicio"))) {
            String tipo = periodo.getTipo();
            if (tipo == null || !periodo.getFin().isAfter(periodo.getInicio())) {
                continue;
            }
            UUID titular = entidades.id(periodo.getPersona());
            var horario = horarios.computeIfAbsent(titular, id -> new Horario(new ArrayList<>(), new ArrayList<>()));
            var tramo = new Tramo(titular, periodo.getInicio(), periodo.getFin());
            switch (tipo.strip().toUpperCase(Locale.ROOT)) {
                case "AUSENCIA" -> horario.ausencias().add(tramo);
                case "TURNO", "DISPONIBILIDAD" -> horario.disponibles().add(tramo);
                default -> { }
            }
        }
        return horarios;
    }

    private Map<UUID, List<PersonaCapacitacion>> vigenciasPorCapacitacion(
            List<CapacitacionRequerida> requeridas, List<Tramo> dotacion, UUID personaId) {
        if (requeridas.isEmpty()) {
            return Map.of();
        }
        var personas = new HashSet<UUID>();
        personas.add(personaId);
        dotacion.forEach(tramo -> personas.add(tramo.personaId()));
        var tipos = requeridas.stream().map(CapacitacionRequerida::capacitacionId).toList();
        return capacitaciones.findAll((raiz, consulta, criterios) -> criterios.and(
                        raiz.get("persona").get("id").in(personas),
                        raiz.get("capacitacion").get("id").in(tipos)), Sort.by("obtenidaEn", "id"))
                .stream().collect(Collectors.groupingBy(registro -> entidades.id(registro.getCapacitacion())));
    }

    private void verificarCapacitacion(CapacitacionRequerida requisito, List<PersonaCapacitacion> registros,
                                      List<Tramo> dotacion, Tramo nuevaAsignacion, IntervaloConsulta intervalo,
                                      VigenciaCapacitacion.Fechas fechas, List<Hallazgo> bloqueos,
                                      List<Hallazgo> advertencias) {
        var vigentes = new HashMap<UUID, List<IntervaloConsulta>>();
        for (var registro : registros) {
            var tramo = vigencia.tramoVigente(registro, intervalo, fechas);
            if (tramo != null) {
                vigentes.computeIfAbsent(entidades.id(registro.getPersona()), id -> new ArrayList<>()).add(tramo);
            }
        }
        int cubiertos = CoberturaPersonal.minima(intervalo, tramosCalificados(dotacion, vigentes));
        if (cubiertos >= requisito.cantidadPersonas()) {
            return;
        }

        UUID capacitacionId = requisito.capacitacionId();
        if (CoberturaPersonal.minima(intervalo, tramosCalificados(List.of(nuevaAsignacion), vigentes)) > 0) {
            advertencias.add(new Hallazgo(Codigo.COBERTURA_CAPACITACION_INSUFICIENTE,
                    "La línea necesita más personas habilitadas para esta capacitación.",
                    capacitacionId, requisito.cantidadPersonas(), cubiertos));
            return;
        }

        boolean vencida = registros.stream()
                .filter(registro -> nuevaAsignacion.personaId().equals(entidades.id(registro.getPersona())))
                .map(registro -> vigencia.estado(registro, fechas))
                .anyMatch(estado -> estado == VENCIDA || estado == VENCE_DURANTE_INTERVALO);
        bloqueos.add(new Hallazgo(vencida ? Codigo.CAPACITACION_VENCIDA : Codigo.CAPACITACION_FALTANTE,
                "La línea necesita esta capacitación y la persona no tiene vigencia durante todo el intervalo.",
                capacitacionId, requisito.cantidadPersonas(), cubiertos));
    }

    private static List<Tramo> tramosCalificados(List<Tramo> dotacion, Map<UUID, List<IntervaloConsulta>> vigentes) {
        var resultado = new ArrayList<Tramo>();
        for (Tramo asignacion : dotacion) {
            for (IntervaloConsulta vigencia : vigentes.getOrDefault(asignacion.personaId(), List.of())) {
                var interseccion = asignacion.interseccion(vigencia);
                if (interseccion != null) {
                    resultado.add(interseccion);
                }
            }
        }
        return resultado;
    }

    private static Hallazgo hallazgo(Codigo codigo, String detalle) {
        return new Hallazgo(codigo, detalle, null, null, null);
    }

    private record Horario(List<Tramo> disponibles, List<Tramo> ausencias) {

        private static final Horario VACIO = new Horario(List.of(), List.of());

        List<Tramo> cobertura(Tramo asignacion) {
            return CoberturaPersonal.disponiblesEn(asignacion, disponibles, ausencias);
        }
    }
}
