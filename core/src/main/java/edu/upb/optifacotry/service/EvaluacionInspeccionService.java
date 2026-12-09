package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.ControlFaltante;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.Medicion;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.Motivo;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.RangoMuestras;
import edu.upb.optifacotry.repository.dto.response.EvaluacionInspeccionResponseDto.Resultado;
import edu.upb.optifacotry.repository.entity.Inspeccion;
import edu.upb.optifacotry.repository.entity.MuestraInspeccion;
import edu.upb.optifacotry.repository.entity.ResultadoInspeccion;
import edu.upb.optifacotry.repository.repos.ControlInspeccionRepository;
import edu.upb.optifacotry.repository.repos.MuestraInspeccionRepository;
import edu.upb.optifacotry.repository.repos.ResultadoInspeccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InspeccionNoAprobableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class EvaluacionInspeccionService {

    private final ContextoInspeccion contexto;
    private final MuestraInspeccionRepository muestras;
    private final ControlInspeccionRepository controles;
    private final ResultadoInspeccionRepository resultados;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;

    public EvaluacionInspeccionService(ContextoInspeccion contexto, MuestraInspeccionRepository muestras,
                                       ControlInspeccionRepository controles, ResultadoInspeccionRepository resultados,
                                       PermisosService permisos, EntidadesJpa entidades) {
        this.contexto = contexto;
        this.muestras = muestras;
        this.controles = controles;
        this.resultados = resultados;
        this.permisos = permisos;
        this.entidades = entidades;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EvaluacionInspeccionResponseDto consultar(UUID id) {
        var inspeccion = contexto.buscarVisible(id, permisos.actorActual().areas());
        if (!inspeccion.isRegistroPorMuestras()) {
            throw new ConflictException("La inspección histórica carece del registro de muestras necesario para evaluarla.");
        }
        return evaluar(inspeccion, mediciones(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public EvaluacionInspeccionResponseDto aprobar(UUID id) {
        // El mismo bloqueo de la inspección protege los cambios de muestras, resultados y cantidad prevista.
        var inspeccion = contexto.bloquearParaEditar(id, permisos.actorActual().areas());
        var registradas = mediciones(id);
        var evaluacion = evaluar(inspeccion, registradas);
        if (!evaluacion.puedeAprobar()) {
            throw new InspeccionNoAprobableException(evaluacion);
        }

        registradas.forEach(resultado -> resultado.setResultado(Resultado.CONFORME.name()));
        inspeccion.setEstado(ContextoInspeccion.APROBADA);
        return new EvaluacionInspeccionResponseDto(
                id, inspeccion.getEstado(), evaluacion.muestrasPrevistas(), evaluacion.muestrasRegistradas(),
                true, false, List.of(), List.of(), evaluacion.mediciones(), List.of());
    }

    private List<ResultadoInspeccion> mediciones(UUID id) {
        return resultados.findByInspeccion_IdOrderByControl_IdAscIdAsc(id).stream()
                .filter(resultado -> resultado.getMuestra() != null).toList();
    }

    private EvaluacionInspeccionResponseDto evaluar(Inspeccion inspeccion, List<ResultadoInspeccion> registradas) {
        UUID id = inspeccion.getId();
        var muestrasRegistradas = muestras.findByInspeccion_IdOrderByNumero(id);
        var controlesObligatorios = controles.findByInspeccion_IdOrderByNombreAscIdAsc(id).stream()
                .filter(control -> control.isObligatorio()).map(control -> entidades.id(control.getControl())).toList();
        var resultadosPorMuestra = registradas.stream()
                .collect(Collectors.groupingBy(resultado -> entidades.id(resultado.getMuestra())));
        var controlesFaltantes = new ArrayList<ControlFaltante>();
        var evaluadas = new ArrayList<Medicion>();
        for (var muestra : muestrasRegistradas) {
            var resultadosMuestra = resultadosPorMuestra.getOrDefault(muestra.getId(), List.of());
            var controlesMedidos = resultadosMuestra.stream().map(resultado -> entidades.id(resultado.getControl()))
                    .collect(Collectors.toSet());
            for (UUID control : controlesObligatorios) {
                if (!controlesMedidos.contains(control)) {
                    controlesFaltantes.add(new ControlFaltante(muestra.getId(), muestra.getNumero(), control));
                }
            }
            resultadosMuestra.forEach(resultado -> evaluadas.add(evaluarMedicion(muestra, resultado)));
        }

        int previstas = inspeccion.getCantidadMuestras();
        var muestrasFaltantes = identificarMuestrasFaltantes(previstas, muestrasRegistradas);
        var desviaciones = evaluadas.stream().filter(medicion -> medicion.resultado() != Resultado.CONFORME).toList();
        boolean completa = muestrasFaltantes.isEmpty() && controlesFaltantes.isEmpty();
        boolean puedeAprobar = completa && desviaciones.isEmpty() && ContextoInspeccion.PENDIENTE.equals(inspeccion.getEstado());
        return new EvaluacionInspeccionResponseDto(id, inspeccion.getEstado(), previstas, muestrasRegistradas.size(),
                completa, puedeAprobar, muestrasFaltantes, List.copyOf(controlesFaltantes), List.copyOf(evaluadas),
                desviaciones);
    }

    private static List<RangoMuestras> identificarMuestrasFaltantes(int previstas, List<MuestraInspeccion> registradas) {
        var faltantes = new ArrayList<RangoMuestras>();
        long siguiente = 1;
        for (var muestra : registradas) {
            int numero = muestra.getNumero();
            if (numero > siguiente) {
                faltantes.add(new RangoMuestras((int) siguiente, numero - 1));
            }
            siguiente = (long) numero + 1;
        }
        if (siguiente <= previstas) {
            faltantes.add(new RangoMuestras((int) siguiente, previstas));
        }
        return List.copyOf(faltantes);
    }

    private Medicion evaluarMedicion(MuestraInspeccion muestra, ResultadoInspeccion medicion) {
        Motivo motivo = comparar(medicion.getCriterioAplicado(), medicion.getValor());
        Resultado resultado = switch (motivo) {
            case null -> Resultado.CONFORME;
            case BAJO_MINIMO, SOBRE_MAXIMO -> Resultado.NO_CONFORME;
            case VALOR_NO_NUMERICO, CRITERIO_NO_EVALUABLE -> Resultado.NO_EVALUABLE;
        };
        return new Medicion(medicion.getId(), muestra.getId(), muestra.getNumero(), entidades.id(medicion.getControl()),
                medicion.getValor(), medicion.getUnidad(), medicion.getCriterioAplicado(), resultado, motivo);
    }

    private static Motivo comparar(JsonNode criterio, JsonNode medicion) {
        if (criterio == null || !criterio.isObject() || criterio.isEmpty()) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        JsonNode minimo = criterio.get("minimo");
        JsonNode maximo = criterio.get("maximo");
        int limites = (minimo == null ? 0 : 1) + (maximo == null ? 0 : 1);
        if (criterio.size() != limites || (minimo != null && !minimo.isNumber())
                || (maximo != null && !maximo.isNumber())) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        if (minimo != null && maximo != null && minimo.decimalValue().compareTo(maximo.decimalValue()) > 0) {
            return Motivo.CRITERIO_NO_EVALUABLE;
        }
        if (medicion == null || !medicion.isNumber()) {
            return Motivo.VALOR_NO_NUMERICO;
        }

        var valor = medicion.decimalValue();
        if (minimo != null && valor.compareTo(minimo.decimalValue()) < 0) {
            return Motivo.BAJO_MINIMO;
        }
        if (maximo != null && valor.compareTo(maximo.decimalValue()) > 0) {
            return Motivo.SOBRE_MAXIMO;
        }
        return null;
    }
}
