package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record OperacionConsolidacionRequestDto(
        @JsonProperty(value = "operacionOrdenId", required = true) UUID operacionOrdenId) {
}
