package edu.upb.optifacotry.repository.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "retornos_servicio")
public class RetornoServicio extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "intervencion_id", foreignKey = @ForeignKey(name = "fk_retornos_servicio_intervencion_id"))
    private Intervencion intervencion;

    @Column(name = "orden_evaluacion", insertable = false, updatable = false)
    private Long ordenEvaluacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "maquina_id")
    private Maquina maquina;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por")
    private Usuario registradoPor;

    @Column(name = "registrado_en")
    private Instant registradoEn;

    @Column(name = "sin_condiciones_pendientes")
    private Boolean sinCondicionesPendientes;

    @Column(name = "verificaciones", columnDefinition = "text")
    private String verificaciones;

    @Column(name = "resultados", columnDefinition = "text")
    private String resultados;

    @Column(name = "condiciones_pendientes", columnDefinition = "text")
    private String condicionesPendientes;

    @Column(name = "restricciones_revisadas")
    private Boolean restriccionesRevisadas;

    @Column(name = "decision", columnDefinition = "text")
    private String decision;

    @Column(name = "motivo", columnDefinition = "text")
    private String motivo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "responsable_id", foreignKey = @ForeignKey(name = "fk_retornos_servicio_responsable_id"))
    private Usuario responsable;

    @Column(name = "decidido_en")
    private Instant decididoEn;
}
