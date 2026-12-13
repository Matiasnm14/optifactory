package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Tipo;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto.Contexto;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto.Opcion;
import edu.upb.optifacotry.repository.entity.Alternativa;
import edu.upb.optifacotry.repository.entity.EvaluacionInterrupcion;
import edu.upb.optifacotry.repository.repos.AlternativaRepository;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Component
class AlternativasGuardadas {
    private final AlternativaRepository alternativas;
    private final EntidadesJpa entidades;
    private final JsonMapper json;

    AlternativasGuardadas(AlternativaRepository alternativas, EntidadesJpa entidades, JsonMapper json) {
        this.alternativas = alternativas;
        this.entidades = entidades;
        this.json = json;
    }

    Optional<Comparacion> recuperar(EvaluacionInterrupcion evaluacion) {
        var registros = alternativas.findByEvaluacionId(evaluacion.getId());
        if (registros.size() < 2) return Optional.empty();

        var opciones = new ArrayList<OpcionGuardada>();
        Contexto contexto = null;
        for (var registro : registros) {
            var supuesto = leerSupuesto(registro);
            if (supuesto == null || !coincideConEvaluacion(supuesto.contexto(), evaluacion)) {
                return Optional.empty();
            }
            if (contexto != null && !contexto.equals(supuesto.contexto())) return Optional.empty();
            contexto = supuesto.contexto();
            opciones.add(new OpcionGuardada(supuesto.posicion(), toOpcion(registro, supuesto)));
        }

        opciones.sort(Comparator.comparingInt(OpcionGuardada::posicion));
        for (int i = 0; i < opciones.size(); i++) {
            if (opciones.get(i).posicion() != i) return Optional.empty();
        }
        return Optional.of(new Comparacion(contexto, opciones.stream().map(OpcionGuardada::opcion).toList()));
    }

    private Supuesto leerSupuesto(Alternativa alternativa) {
        var datos = alternativa.getSupuestos();
        var recursos = alternativa.getRecursosRequeridos();
        if (datos == null || !datos.isObject() || alternativa.getNombre() == null || alternativa.getNombre().isBlank()
                || recursos == null || !recursos.isObject() || !recursos.path("materiales").isArray()
                || !recursos.path("maquinasPorOperacion").isArray() || !recursos.path("controlesCalidadObligatorios").isArray()
                || alternativa.getRestricciones() == null || !alternativa.getRestricciones().isObject()
                || alternativa.getDatosNoVerificables() == null || !alternativa.getDatosNoVerificables().isObject()) {
            return null;
        }

        try {
            var supuesto = json.treeToValue(datos, Supuesto.class);
            if (supuesto.posicion() == null || supuesto.tipo() == null || supuesto.lineaId() == null
                    || supuesto.descripcion() == null || supuesto.descripcion().isBlank()) {
                return null;
            }
            return supuesto;
        } catch (JacksonException exception) {
            return null;
        }
    }

    private boolean coincideConEvaluacion(Contexto contexto, EvaluacionInterrupcion evaluacion) {
        return contexto != null && contexto.ordenId() != null && contexto.paradaId() != null && contexto.evaluadaEn() != null
                && contexto.ordenId().equals(entidades.id(evaluacion.getOrden()))
                && contexto.paradaId().equals(entidades.id(evaluacion.getParada()))
                && Objects.equals(contexto.evaluadaEn(), evaluacion.getEvaluadaEn());
    }

    private Opcion toOpcion(Alternativa alternativa, Supuesto supuesto) {
        var contexto = supuesto.contexto();
        return new Opcion(alternativa.getId(), alternativa.getNombre(), supuesto.tipo(), supuesto.lineaId(), supuesto.linea(),
                supuesto.disponibleDesde(), supuesto.inicioEstimado(), supuesto.descripcion(), contexto.cantidadPendiente(),
                contexto.evaluadaEn(), alternativa.getFinalizacionEstimada(), supuesto.retrasoSegundos(),
                alternativa.getRecursosRequeridos(), alternativa.getRestricciones(), alternativa.getDatosNoVerificables());
    }

    record Supuesto(Integer posicion, Tipo tipo, UUID lineaId, String linea, Instant disponibleDesde,
                    Instant inicioEstimado, String descripcion, Long retrasoSegundos, Contexto contexto) {
    }

    record Comparacion(Contexto contexto, List<Opcion> opciones) {
    }

    private record OpcionGuardada(int posicion, Opcion opcion) {
    }
}
