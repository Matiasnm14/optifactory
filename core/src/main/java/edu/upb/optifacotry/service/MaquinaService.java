package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.MaquinaRequestDto;
import edu.upb.optifacotry.repository.dto.request.MaquinaUpdateDto;
import edu.upb.optifacotry.repository.dto.response.MaquinaResponseDto;
import edu.upb.optifacotry.repository.entity.FuenteIntegracion;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import edu.upb.optifacotry.repository.repos.MaquinaRepository;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;
import java.util.UUID;

@Service
public class MaquinaService extends CrudAuditableService<Maquina, MaquinaRequestDto, MaquinaResponseDto> {
    private final LineaRepository lineas;

    public MaquinaService(MaquinaRepository repository, LineaRepository lineas,
                          AuditoriaCambioService auditoria, JsonMapper json) {
        super(repository, auditoria, json, "maquinas");
        this.lineas = lineas;
    }

    @Override
    protected Maquina newEntity() {
        return new Maquina();
    }

    @Override
    protected void applyRequest(MaquinaRequestDto request, Maquina entity) {
        entity.setCodigo(request.codigo());
        entity.setLinea(reference(Linea.class, request.lineaId()));
        entity.setFuente(reference(FuenteIntegracion.class, request.fuenteId()));
        entity.setNombre(request.nombre());
        entity.setUbicacion(request.ubicacion());
        entity.setIdentificadorExterno(request.identificadorExterno());
        entity.setActivo(request.activo());
    }

    @Override
    protected void despuesDeCrear(Maquina entity, MaquinaResponseDto response, PermisosService.Actor actor) {
        validarAsignacion(response);
        acceso(AccionPermiso.CREAR, actor).verificar(entity);
        super.despuesDeCrear(entity, response, actor);
    }

    @Override
    protected void despuesDeActualizar(Maquina entity, MaquinaResponseDto response, Object anterior,
                                       PermisosService.Actor actor) {
        MaquinaResponseDto previo = (MaquinaResponseDto) anterior;
        if (!Objects.equals(previo.lineaId(), response.lineaId())) {
            validarAsignacion(response);
            acceso(AccionPermiso.MODIFICAR, actor).verificar(entity);
        }
        super.despuesDeActualizar(entity, response, anterior, actor);
    }

    private void validarAsignacion(MaquinaResponseDto maquina) {
        if (maquina.lineaId() == null) {
            return;
        }
        if (Boolean.FALSE.equals(maquina.activo())) {
            throw new ConflictException("No se puede asignar una máquina desactivada a una línea.");
        }
        RecursosActivos.verificarLinea(entityManager, maquina.lineaId());
    }

    @Override
    protected MaquinaResponseDto toResponse(Maquina entity) {
        return new MaquinaResponseDto(entity.getId(), entity.getCodigo(), referenceId(entity.getLinea()),
                referenceId(entity.getFuente()), entity.getNombre(), entity.getUbicacion(),
                entity.getIdentificadorExterno(), entity.getActivo());
    }

    @Transactional
    public ResponseEntity<?> crearMaquinaSinLinea(MaquinaRequestDto request) {
        create(new MaquinaRequestDto(null, request.codigo(), request.nombre(), null, request.ubicacion(),
                request.activo(), null, null));
        return ResponseEntity.ok().build();
    }

    @Transactional
    public ResponseEntity<?> updateData(MaquinaUpdateDto request) {
        Maquina actual;
        try {
            actual = findEntityForUpdate(request.id());
        } catch (ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
        acceso(AccionPermiso.MODIFICAR).verificar(actual);
        UUID lineaId = request.idLine() != null && lineas.existsById(request.idLine())
                ? request.idLine() : referenceId(actual.getLinea());
        update(request.id(), datosActualizados(actual, lineaId, request.ubicacion()));
        return ResponseEntity.ok().build();
    }

    @Transactional
    public ResponseEntity<?> asignarUbicacion(UUID id, String ubicacion) {
        Maquina actual;
        try {
            actual = findEntityForUpdate(id);
        } catch (ResourceNotFoundException exception) {
            return ResponseEntity.notFound().build();
        }
        acceso(AccionPermiso.MODIFICAR).verificar(actual);
        update(id, datosActualizados(actual, referenceId(actual.getLinea()), ubicacion));
        return ResponseEntity.ok().build();
    }

    private MaquinaRequestDto datosActualizados(Maquina actual, UUID lineaId, String ubicacion) {
        return new MaquinaRequestDto(actual.getId(), actual.getCodigo(), actual.getNombre(), lineaId, ubicacion,
                actual.getActivo(), referenceId(actual.getFuente()), actual.getIdentificadorExterno());
    }
}
