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

@Getter
@Setter
@Entity
@Table(name = "historial_disponibilidad_retorno")
public class HistorialDisponibilidadRetorno extends BaseEntity {
    @Column(name = "orden", insertable = false, updatable = false)
    private Long orden;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "maquina_id", nullable = false)
    private Maquina maquina;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "evaluacion_id", nullable = false)
    private RetornoServicio evaluacion;
    @Column(name = "evento", nullable = false, columnDefinition = "text")
    private String evento;
    @Column(name = "estado", nullable = false, columnDefinition = "text")
    private String estado;
    @Column(name = "motivo", nullable = false, columnDefinition = "text")
    private String motivo;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "responsable_id", nullable = false)
    private Usuario responsable;
    @Column(name = "ocurrido_en", nullable = false)
    private Instant ocurridoEn;
}
