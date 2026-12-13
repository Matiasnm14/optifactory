package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto;
import edu.upb.optifacotry.repository.dto.request.CompararAlternativasRequestDto.Tipo;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto.Contexto;
import edu.upb.optifacotry.repository.dto.response.ComparacionInterrupcionResponseDto.Opcion;
import edu.upb.optifacotry.repository.entity.Alternativa;
import edu.upb.optifacotry.repository.entity.EvaluacionInterrupcion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.OrdenProduccion;
import edu.upb.optifacotry.repository.entity.Parada;
import edu.upb.optifacotry.repository.entity.Usuario;
import edu.upb.optifacotry.repository.repos.AlternativaRepository;
import edu.upb.optifacotry.repository.repos.EvaluacionInterrupcionRepository;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.OrdenProduccionRepository;
import edu.upb.optifacotry.repository.repos.ParadaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
@PreAuthorize("@permisosService.tieneAlgunRol('SUPERVISION_PRODUCCION')")
public class ComparacionInterrupcionService {
    private final OrdenProduccionRepository ordenes;
    private final ParadaRepository paradas;
    private final LineaRepository lineas;
    private final EvaluacionInterrupcionRepository evaluaciones;
    private final AlternativaRepository alternativas;
    private final OrdenProduccionService avance;
    private final CalculoAlternativasOperativas calculo;
    private final DecisionAlternativaService decisiones;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final JsonMapper json;
    private final ZoneId zona;

    public ComparacionInterrupcionService(OrdenProduccionRepository ordenes, ParadaRepository paradas,
            LineaRepository lineas, EvaluacionInterrupcionRepository evaluaciones, AlternativaRepository alternativas,
            OrdenProduccionService avance, CalculoAlternativasOperativas calculo, DecisionAlternativaService decisiones,
            PermisosService permisos,
            EntidadesJpa entidades, JsonMapper json, @Value("${optifactory.hu27.zona:America/La_Paz}") String zona) {
        this.ordenes = ordenes;
        this.paradas = paradas;
        this.lineas = lineas;
        this.evaluaciones = evaluaciones;
        this.alternativas = alternativas;
        this.avance = avance;
        this.calculo = calculo;
        this.decisiones = decisiones;
        this.permisos = permisos;
        this.entidades = entidades;
        this.json = json;
        this.zona = ZoneId.of(zona);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Contexto consultarContexto(UUID ordenId, UUID paradaId) {
        return identificar(ordenId, paradaId).contexto();
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ComparacionInterrupcionResponseDto comparar(CompararAlternativasRequestDto solicitud) {
        if (solicitud.alternativas().stream().map(opcion -> opcion.nombre().strip().toLowerCase(Locale.ROOT))
                .distinct().count() != solicitud.alternativas().size()) {
            throw new InvalidRequestException("Identifica cada alternativa con un nombre distinto.");
        }
        var caso = identificar(solicitud.ordenId(), solicitud.paradaId());
        var opciones = new ArrayList<OpcionCalculada>();
        for (var opcion : solicitud.alternativas()) {
            opciones.add(calcular(caso, opcion));
        }
        var evaluacion = new EvaluacionInterrupcion();
        evaluacion.setOrden(caso.orden());
        evaluacion.setParada(caso.parada());
        evaluacion.setOrigen("PARADA");
        evaluacion.setCantidadPendiente(caso.contexto().cantidadPendiente());
        evaluacion.setEvaluadaEn(caso.contexto().evaluadaEn());
        evaluacion.setAutor(entidades.referencia(Usuario.class, permisos.actorActual().usuarioId()));
        evaluaciones.save(evaluacion);

        for (int i = 0; i < opciones.size(); i++) {
            guardar(evaluacion, caso.contexto(), opciones.get(i), i);
        }
        return recuperar(evaluacion);
    }

    @Transactional(readOnly = true)
    public ComparacionInterrupcionResponseDto consultar(UUID id) {
        var filtro = EvaluacionInterrupcionRepository.visibles(permisos.actorActual().areas())
                .and((r, q, c) -> c.equal(r.get("id"), id));
        return recuperar(evaluaciones.findOne(filtro).orElseThrow(() -> new ResourceNotFoundException(id)));
    }

    private Caso identificar(UUID ordenId, UUID paradaId) {
        var areas = permisos.actorActual().areas();
        var orden = ordenes.findOne(OrdenProduccionRepository.visibles(areas)
                .and((r, q, c) -> c.equal(r.get("id"), ordenId)))
                .orElseThrow(() -> new ResourceNotFoundException(ordenId));
        var parada = paradas.findOne(ParadaRepository.visibles(areas)
                .and((r, q, c) -> c.equal(r.get("id"), paradaId)))
                .orElseThrow(() -> new ResourceNotFoundException(paradaId));
        var maquina = parada.getMaquina();
        var linea = parada.getLinea() != null ? parada.getLinea() : maquina == null ? null : maquina.getLinea();
        if (parada.getOrden() != null ? !ordenId.equals(entidades.id(parada.getOrden()))
                : linea == null || !entidades.id(linea).equals(entidades.id(orden.getLinea()))) {
            throw new ConflictException("La parada debe estar asociada a la orden o, si no declara orden, a su línea.");
        }
        if (linea == null) linea = orden.getLinea();
        if (linea != null && !Objects.equals(entidades.id(orden.getArea()), entidades.id(linea.getArea()))) {
            throw new ConflictException("La línea afectada debe pertenecer al área de la orden.");
        }
        var actual = avance.obtenerAvance(ordenId);
        var producto = orden.getVersion() == null ? null : orden.getVersion().getProducto();
        var limite = orden.getFinProgramado();
        if (limite == null && orden.getFechaObjetivo() != null) {
            limite = orden.getFechaObjetivo().plusDays(1).atStartOfDay(zona).toInstant();
        }
        var contexto = new Contexto(ordenId, orden.getCodigo(), paradaId, parada.getInicio(), parada.getFin(),
                parada.getDescripcion(), entidades.id(linea), linea == null ? null : linea.getNombre(),
                entidades.id(maquina), maquina == null ? null : maquina.getNombre(),
                producto == null ? null : producto.getUnidad(), actual.aceptadasFaltantes(),
                actual.revision(), actual.estado().name(), limite, Instant.now().truncatedTo(ChronoUnit.MILLIS));
        return new Caso(orden, parada, contexto);
    }

    private OpcionCalculada calcular(Caso caso, CompararAlternativasRequestDto.Opcion opcion) {
        UUID lineaAfectada = caso.contexto().lineaAfectadaId();
        UUID lineaId = opcion.tipo() == Tipo.ESPERAR_REPARACION ? lineaAfectada : opcion.lineaId();
        if (lineaId == null
                || (opcion.tipo() == Tipo.ESPERAR_REPARACION && opcion.lineaId() != null && !lineaId.equals(opcion.lineaId()))
                || (opcion.tipo() == Tipo.TRASLADAR_PRODUCCION && lineaId.equals(lineaAfectada))) {
            throw new InvalidRequestException("Para esperar usa la línea afectada y para trasladar selecciona otra línea.");
        }

        UUID areaId = entidades.id(caso.orden().getArea());
        var linea = lineas.findOne(LineaRepository.visibles(java.util.Set.of(areaId))
                .and((r, q, c) -> c.equal(r.get("id"), lineaId)))
                .orElseThrow(() -> new ResourceNotFoundException(lineaId));
        return new OpcionCalculada(opcion, linea, calculo.evaluar(caso.orden(), caso.contexto(), linea, opcion));
    }

    private void guardar(EvaluacionInterrupcion evaluacion, Contexto contexto, OpcionCalculada calculada, int posicion) {
        var opcion = calculada.opcion();
        var linea = calculada.linea();
        var resultado = calculada.resultado();
        var alternativa = new Alternativa();
        alternativa.setEvaluacion(evaluacion);
        alternativa.setNombre(opcion.nombre().strip());
        alternativa.setDescripcion(opcion.tipo().name());
        var datos = new Supuesto(posicion, opcion.tipo(), linea.getId(), linea.getNombre(), opcion.disponibleDesde(),
                resultado.inicio(), opcion.supuestos().strip(), resultado.retraso(), contexto);
        alternativa.setSupuestos(json.valueToTree(datos));
        alternativa.setFinalizacionEstimada(resultado.fin());
        alternativa.setRetraso(resultado.retraso() == null ? null : resultado.retraso() + " seconds");
        alternativa.setRecursosRequeridos(resultado.recursos());
        alternativa.setRestricciones(resultado.restricciones());
        alternativa.setDatosNoVerificables(resultado.faltantes());
        alternativas.save(alternativa);
    }

    private ComparacionInterrupcionResponseDto recuperar(EvaluacionInterrupcion evaluacion) {
        var opciones = alternativas.findByEvaluacionId(evaluacion.getId()).stream()
                .filter(item -> item.getSupuestos() != null && item.getSupuestos().hasNonNull("contexto"))
                .map(item -> new AlternativaGuardada(item, json.treeToValue(item.getSupuestos(), Supuesto.class)))
                .sorted(java.util.Comparator.comparingInt(item -> item.supuesto().posicion())).toList();
        if (opciones.size() < 2) throw new ResourceNotFoundException(evaluacion.getId());
        var contexto = opciones.getFirst().supuesto().contexto();
        return new ComparacionInterrupcionResponseDto(evaluacion.getId(), entidades.id(evaluacion.getAutor()),
                contexto, opciones.stream().map(item -> toOpcion(contexto, item)).toList(), decisiones.decisionDe(evaluacion));
    }

    private Opcion toOpcion(Contexto contexto, AlternativaGuardada guardada) {
        var item = guardada.alternativa();
        var supuesto = guardada.supuesto();
        return new Opcion(item.getId(), item.getNombre(), supuesto.tipo(), supuesto.lineaId(), supuesto.linea(),
                supuesto.disponibleDesde(), supuesto.inicioEstimado(), supuesto.descripcion(), contexto.cantidadPendiente(),
                contexto.evaluadaEn(), item.getFinalizacionEstimada(), supuesto.retrasoSegundos(), item.getRecursosRequeridos(),
                item.getRestricciones(), item.getDatosNoVerificables());
    }

    private record Caso(OrdenProduccion orden, Parada parada, Contexto contexto) {
    }

    private record Supuesto(int posicion, Tipo tipo, UUID lineaId, String linea, Instant disponibleDesde,
                            Instant inicioEstimado, String descripcion, Long retrasoSegundos, Contexto contexto) {
    }

    private record OpcionCalculada(CompararAlternativasRequestDto.Opcion opcion, Linea linea,
                                  CalculoAlternativasOperativas.Resultado resultado) {
    }

    private record AlternativaGuardada(Alternativa alternativa, Supuesto supuesto) {
    }
}
