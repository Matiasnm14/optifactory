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
@Table(name = "verificaciones_retorno_servicio")
public class VerificacionRetornoServicio extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "retorno_id", nullable = false)
    private RetornoServicio retorno;
    @Column(name = "descripcion", nullable = false, columnDefinition = "text")
    private String descripcion;
    @Column(name = "resultado", nullable = false, columnDefinition = "text")
    private String resultado;
    @Column(name = "justificacion", columnDefinition = "text")
    private String justificacion;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registrado_por", nullable = false)
    private Usuario registradoPor;
    @Column(name = "registrado_en", nullable = false)
    private Instant registradoEn;
}
