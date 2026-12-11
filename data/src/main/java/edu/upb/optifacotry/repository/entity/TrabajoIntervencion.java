package edu.upb.optifacotry.repository.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "trabajos_intervencion")
public class TrabajoIntervencion extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "intervencion_id", nullable = false)
    private Intervencion intervencion;

    @Column(name = "clave_operacion", nullable = false)
    private UUID claveOperacion;

    @Column(nullable = false, columnDefinition = "text")
    private String diagnostico;

    @Column(nullable = false, columnDefinition = "text")
    private String actividades;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "responsable_id", nullable = false)
    private Usuario responsable;

    @Column(name = "registrado_en", nullable = false)
    private Instant registradoEn;
}
