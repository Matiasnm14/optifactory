package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.RecursoCompatibleRequestDto;
import edu.upb.optifacotry.repository.dto.response.RecursoCompatibleResponseDto;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.entity.Maquina;
import edu.upb.optifacotry.repository.entity.OperacionProducto;
import edu.upb.optifacotry.repository.entity.RecursoCompatible;
import edu.upb.optifacotry.repository.repos.RecursoCompatibleRepository;
import edu.upb.optifacotry.service.exception.InvalidRequestException;
import edu.upb.optifacotry.service.exception.ConflictException;
import edu.upb.optifacotry.service.exception.ResourceNotFoundException;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class RecursoCompatibleService extends CrudService<RecursoCompatible, RecursoCompatibleRequestDto, RecursoCompatibleResponseDto> {

    public RecursoCompatibleService(RecursoCompatibleRepository repository) {
        super(repository);
    }

    @Override
    protected RecursoCompatible newEntity() {
        return new RecursoCompatible();
    }

    @Override
    protected void applyRequest(RecursoCompatibleRequestDto request, RecursoCompatible entity) {
        boolean sinCapacidad = request.capacidadCantidad() == null && request.capacidadUnidad() == null
                && request.capacidadPeriodoSegundos() == null;
        if (!sinCapacidad && (request.capacidadCantidad() == null || request.capacidadCantidad().signum() <= 0
                || request.capacidadUnidad() == null || request.capacidadUnidad().isBlank()
                || request.capacidadPeriodoSegundos() == null || request.capacidadPeriodoSegundos() <= 0)) {
            throw new InvalidRequestException("La capacidad requiere cantidad positiva, unidad y período positivo.");
        }
        entity.setOperacion(reference(OperacionProducto.class, request.operacionId()));
        entity.setLinea(reference(Linea.class, request.lineaId()));
        entity.setMaquina(reference(Maquina.class, request.maquinaId()));
        entity.setCapacidadCantidad(request.capacidadCantidad());
        entity.setCapacidadUnidad(request.capacidadUnidad());
        entity.setCapacidadPeriodoSegundos(request.capacidadPeriodoSegundos());
    }

    @Override
    protected Object capturarAntesDeActualizar(RecursoCompatible entity) {
        return toResponse(entity);
    }

    @Override
    protected void despuesDeCrear(RecursoCompatible entity, RecursoCompatibleResponseDto response,
                                  PermisosService.Actor actor) {
        validarAsignacion(response);
        acceso(AccionPermiso.CREAR, actor).verificar(entity);
    }

    @Override
    protected void despuesDeActualizar(RecursoCompatible entity, RecursoCompatibleResponseDto response,
                                       Object anterior, PermisosService.Actor actor) {
        RecursoCompatibleResponseDto previo = (RecursoCompatibleResponseDto) anterior;
        if (!Objects.equals(previo.operacionId(), response.operacionId())
                || !Objects.equals(previo.maquinaId(), response.maquinaId())
                || !Objects.equals(previo.lineaId(), response.lineaId())) {
            validarAsignacion(response);
            acceso(AccionPermiso.MODIFICAR, actor).verificar(entity);
        }
    }

    private void validarAsignacion(RecursoCompatibleResponseDto response) {
        TreeSet<UUID> lineas = new TreeSet<>();
        if (response.lineaId() != null) {
            lineas.add(response.lineaId());
        }
        if (response.maquinaId() != null) {
            Maquina maquina = entityManager.find(Maquina.class, response.maquinaId(), LockModeType.PESSIMISTIC_WRITE);
            if (maquina == null) {
                throw new ResourceNotFoundException(response.maquinaId());
            }
            entityManager.refresh(maquina, LockModeType.PESSIMISTIC_WRITE);
            if (Boolean.FALSE.equals(maquina.getActivo())) {
                throw new ConflictException("No se puede asignar una máquina desactivada.");
            }
            UUID lineaId = referenceId(maquina.getLinea());
            if (lineaId != null) {
                lineas.add(lineaId);
            }
        }
        for (UUID lineaId : lineas) {
            RecursosActivos.verificarLinea(entityManager, lineaId);
        }
    }

    @Override
    protected RecursoCompatibleResponseDto toResponse(RecursoCompatible entity) {
        return new RecursoCompatibleResponseDto(
            entity.getId(),
            referenceId(entity.getOperacion()),
            referenceId(entity.getLinea()),
            referenceId(entity.getMaquina()),
            entity.getCapacidadCantidad(),
            entity.getCapacidadUnidad(),
            entity.getCapacidadPeriodoSegundos()
        );
    }
}
