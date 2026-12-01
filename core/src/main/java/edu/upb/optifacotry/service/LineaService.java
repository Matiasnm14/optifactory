package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.request.LineaRequestDto;
import edu.upb.optifacotry.repository.dto.response.LineaResponseDto;
import edu.upb.optifacotry.repository.entity.Area;
import edu.upb.optifacotry.repository.entity.Linea;
import edu.upb.optifacotry.repository.repos.LineaRepository;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

@Service
public class LineaService extends CrudAuditableService<Linea, LineaRequestDto, LineaResponseDto> {

    public LineaService(LineaRepository repository, AuditoriaCambioService auditoria, JsonMapper json) {
        super(repository, auditoria, json, "lineas");
    }

    @Override
    protected Linea newEntity() {
        return new Linea();
    }

    @Override
    protected void applyRequest(LineaRequestDto request, Linea entity) {
        entity.setArea(reference(Area.class, request.areaId()));
        entity.setNombre(request.nombre());
        entity.setUbicacion(request.ubicacion());
        entity.setCapacidad(request.capacidad());
        entity.setUnidadCapacidad(request.unidadCapacidad());
        entity.setPeriodoCapacidad(request.periodoCapacidad());
        entity.setDotacionMinima(request.dotacionMinima());
        entity.setActivo(request.activo());
    }

    private Linea obtenerLinea(UUID lineaId) {
        Optional<Linea> linea = repository.findById(lineaId);
        return linea.orElse(null);
    }

    @Override
    protected LineaResponseDto toResponse(Linea entity) {
        return new LineaResponseDto(
            entity.getId(),
            referenceId(entity.getArea()),
            entity.getNombre(),
            entity.getUbicacion(),
            entity.getCapacidad(),
            entity.getUnidadCapacidad(),
            entity.getPeriodoCapacidad(),
            entity.getDotacionMinima(),
            entity.getActivo()
        );
    }
}
