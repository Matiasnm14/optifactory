package edu.upb.optifacotry.repository.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "habilitaciones_correccion_cerrada")
public class HabilitacionCorreccionCerrada extends BaseEntity {

    @Column(name = "usuario_id", nullable = false)
    private UUID usuarioId;

    @Column(name = "area_id", nullable = false)
    private UUID areaId;

    @Column(name = "otorgada_por", nullable = false)
    private UUID otorgadaPor;

    @Column(name = "otorgada_en", nullable = false)
    private Instant otorgadaEn;

    @Column(name = "retirada_por")
    private UUID retiradaPor;

    @Column(name = "retirada_en")
    private Instant retiradaEn;
}
