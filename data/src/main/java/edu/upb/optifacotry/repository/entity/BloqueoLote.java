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
@Table(name = "bloqueos_lote")
public class BloqueoLote extends BaseEntity {

    @Column(name = "cantidad_recepcion", columnDefinition = "numeric")
    private BigDecimal cantidadRecepcion;

    @Column(name = "clave_operacion", unique = true)
    private UUID claveOperacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reserva_id")
    private ReservaMaterial reserva;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lote_id", foreignKey = @ForeignKey(name = "fk_bloqueos_lote_lote_id"))
    private Lote lote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "almacen_id", foreignKey = @ForeignKey(name = "fk_bloqueos_lote_almacen_id"))
    private Almacen almacen;

    @Column(name = "cantidad", columnDefinition = "numeric")
    @ColumnTransformer(read = "case when abs(cantidad) < cast('Infinity' as numeric) then cantidad end")
    private BigDecimal cantidad;

    @Formula("case when abs(cantidad) >= cast('Infinity' as numeric) then cast(cantidad as text) end")
    private String cantidadNoFinita;

    @Column(name = "usos_restringidos", columnDefinition = "text")
    private String usosRestringidos;

    @Column(name = "motivo", columnDefinition = "text")
    private String motivo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "responsable_id", foreignKey = @ForeignKey(name = "fk_bloqueos_lote_responsable_id"))
    private Usuario responsable;

    @Column(name = "bloqueado_en")
    private Instant bloqueadoEn;
}
