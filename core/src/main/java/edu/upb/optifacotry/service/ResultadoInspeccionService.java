package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.ResultadoInspeccionRequestDto;
import edu.upb.optifacotry.repository.dto.response.ResultadoInspeccionResponseDto;
import edu.upb.optifacotry.repository.entity.ResultadoInspeccion;
import edu.upb.optifacotry.repository.repos.ControlInspeccionRepository;
import edu.upb.optifacotry.repository.repos.MuestraInspeccionRepository;
import edu.upb.optifacotry.repository.repos.ResultadoInspeccionRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class ResultadoInspeccionService {

    private final ResultadoInspeccionRepository repository;
    private final MuestraInspeccionRepository muestras;
    private final ControlInspeccionRepository controles;
    private final PermisosService permisos;
    private final EntidadesJpa entidades;
    private final ContextoInspeccion contexto;

    public ResultadoInspeccionService(ResultadoInspeccionRepository repository, MuestraInspeccionRepository muestras,
                                      ControlInspeccionRepository controles, PermisosService permisos,
                                      EntidadesJpa entidades, ContextoInspeccion contexto) {
        this.repository = repository;
        this.muestras = muestras;
        this.controles = controles;
        this.permisos = permisos;
        this.entidades = entidades;
        this.contexto = contexto;
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true)
    public Page<ResultadoInspeccionResponseDto> findAll(Pageable pageable) {
        return repository.findAll(ResultadoInspeccionRepository.visibles(permisos.actorActual().areas()), pageable)
                .map(resultado -> toResponse(resultado, entidades));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional(readOnly = true)
    public ResultadoInspeccionResponseDto findById(UUID id) {
        var filtro = ResultadoInspeccionRepository.visibles(permisos.actorActual().areas());
        return repository.findOne(filtro.and((raiz, consulta, criterios) -> criterios.equal(raiz.get("id"), id)))
                .map(resultado -> toResponse(resultado, entidades))
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public ResultadoInspeccionResponseDto create(ResultadoInspeccionRequestDto request) {
        var inspeccion = contexto.bloquearParaEditar(request.inspeccionId(), permisos.actorActual().areas());
        var muestra = muestras.findByIdAndInspeccion_Id(request.muestraId(), inspeccion.getId())
                .orElseThrow(() -> new ResourceNotFoundException(request.muestraId()));
        var control = controles.findByInspeccion_IdAndControl_Id(inspeccion.getId(), request.controlId())
                .orElseThrow(() -> new InvalidRequestException("El control no es aplicable a esta inspección."));
        if (repository.existsByMuestra_IdAndControl_Id(muestra.getId(), request.controlId())) {
            throw new ConflictException("La muestra ya tiene un resultado para ese control.");
        }

        var resultado = new ResultadoInspeccion();
        resultado.setInspeccion(inspeccion);
        resultado.setMuestra(muestra);
        resultado.setControl(control.getControl());
        resultado.setUnidad(control.getUnidad());
        resultado.setCriterioAplicado(control.getCriterio());
        guardarValor(resultado, request);
        return toResponse(repository.save(resultado), entidades);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public ResultadoInspeccionResponseDto update(UUID id, ResultadoInspeccionRequestDto request) {
        var resultado = buscarParaEditar(id);
        if (!request.inspeccionId().equals(entidades.id(resultado.getInspeccion()))
                || !request.muestraId().equals(entidades.id(resultado.getMuestra()))
                || !request.controlId().equals(entidades.id(resultado.getControl()))) {
            throw new InvalidRequestException("El resultado conserva su inspección, muestra y control.");
        }
        guardarValor(resultado, request);
        return toResponse(resultado, entidades);
    }

    @PreAuthorize("@permisosService.tieneAlgunRol('CALIDAD')")
    @Transactional
    public void delete(UUID id) {
        repository.delete(buscarParaEditar(id));
    }

    private ResultadoInspeccion buscarParaEditar(UUID id) {
        UUID inspeccionId = repository.findInspeccionId(id).orElseThrow(() -> new ResourceNotFoundException(id));
        contexto.bloquearParaEditar(inspeccionId, permisos.actorActual().areas());
        var resultado = repository.findById(id).orElseThrow(() -> new ResourceNotFoundException(id));
        if (resultado.getMuestra() == null) {
            throw new ConflictException("El resultado corresponde a un registro histórico sin muestra.");
        }
        return resultado;
    }

    private static void guardarValor(ResultadoInspeccion resultado, ResultadoInspeccionRequestDto request) {
        String unidad = request.unidad() == null || request.unidad().isBlank() ? null : request.unidad().strip();
        if (!Objects.equals(unidad, resultado.getUnidad())) {
            throw new InvalidRequestException("La unidad debe coincidir con la unidad del control de la inspección.");
        }
        if (request.valor().isNull()) {
            throw new InvalidRequestException("El resultado debe contener una medición.");
        }
        resultado.setValor(request.valor());
    }

    static ResultadoInspeccionResponseDto toResponse(ResultadoInspeccion resultado, EntidadesJpa entidades) {
        UUID muestraId = entidades.id(resultado.getMuestra());
        String clasificacion = muestraId == null ? resultado.getResultado()
                : CriterioInspeccion.clasificar(resultado).resultado().name();
        return new ResultadoInspeccionResponseDto(resultado.getId(), entidades.id(resultado.getInspeccion()),
                muestraId, entidades.id(resultado.getControl()), resultado.getValor(),
                resultado.getUnidad(), resultado.getCriterioAplicado(), clasificacion);
    }
}
