package edu.upb.optifacotry.service;

import edu.upb.optifacotry.repository.dto.response.ConflictosProgramacionResponseDto.Estado;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class VerificacionMantenimientoProgramado {

    public Estado consultar(UUID lineaId, Instant inicio, Instant fin) {
        // La #47 aportará la fuente de ventanas confirmadas que cubren una línea.
        return Estado.NO_VERIFICADO;
    }
}
