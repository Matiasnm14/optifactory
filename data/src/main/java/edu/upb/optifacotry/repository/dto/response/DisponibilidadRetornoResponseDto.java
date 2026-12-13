package edu.upb.optifacotry.repository.dto.response;

import java.time.Instant;
import java.util.UUID;

public record DisponibilidadRetornoResponseDto(UUID maquinaId, String codigo, String nombre,
        String estado, String motivo, Instant ultimoRegistroEn) {}
