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
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Formula;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "disposiciones_lote")
public class DisposicionLote extends BaseEntity {

    @Column(name = "cantidad_recepcion", columnDefinition = "numeric")
    private BigDecimal cantidadRecepcion;

    @Column(name = "clave_operacion", unique = true)
    private UUID claveOperacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reproceso_origen_id")
    private DisposicionLote reprocesoOrigen;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operacion_orden_id")
    private OperacionOrden operacionOrden;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "movimiento_id", unique = true)
    private MovimientoInventario movimiento;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bloqueo_id", foreignKey = @ForeignKey(name = "fk_disposiciones_lote_bloqueo_id"))
    private BloqueoLote bloqueo;

    @Column(name = "cantidad", columnDefinition = "numeric")
    @ColumnTransformer(read = "case when abs(cantidad) < cast('Infinity' as numeric) then cantidad end")
    private BigDecimal cantidad;

    @Formula("case when abs(cantidad) >= cast('Infinity' as numeric) then cast(cantidad as text) end")
    private String cantidadNoFinita;

    @Column(name = "decision", columnDefinition = "text")
    private String decision;

    @Column(name = "justificacion", columnDefinition = "text")
    private String justificacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "responsable_id", foreignKey = @ForeignKey(name = "fk_disposiciones_lote_responsable_id"))
    private Usuario responsable;

    @Column(name = "decidida_en")
    private Instant decididaEn;
}
