package edu.upb.optifacotry.repository.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "reportes_avance_orden")
public class ReporteAvanceOrden extends BaseEntity {

    @Column(name = "orden_id", nullable = false)
    private UUID ordenId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "orden_id", insertable = false, updatable = false)
    private OrdenProduccion orden;

    @Column(name = "operacion_orden_id", nullable = false)
    private UUID operacionOrdenId;

    @Column(name = "linea_id", nullable = false)
    private UUID lineaId;

    @Column(name = "turno_id", nullable = false)
    private UUID turnoId;

    @Column(nullable = false)
    private long revision;

    @Column(name = "clave_operacion", nullable = false)
    private UUID claveOperacion;

    @Column(nullable = false, columnDefinition = "numeric")
    private BigDecimal procesadas;

    @Column(nullable = false, columnDefinition = "numeric")
    private BigDecimal aceptadas;

    @Column(nullable = false, columnDefinition = "numeric")
    private BigDecimal rechazadas;

    @Column(nullable = false, columnDefinition = "numeric")
    private BigDecimal pendientes;

    @Column(name = "resultado_final", nullable = false)
    private boolean resultadoFinal;

    @Column(nullable = false, length = 2000)
    private String descripcion;

    @Column(name = "responsable_id", nullable = false)
    private UUID responsableId;

    @Column(name = "registrado_en", nullable = false)
    private Instant registradoEn;
}
