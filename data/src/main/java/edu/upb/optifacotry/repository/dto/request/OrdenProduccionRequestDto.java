package edu.upb.optifacotry.repository.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.UUID;

@Getter
@Setter
public class OrdenProduccionRequestDto {

    public enum CampoProgramacion {
        PRIORIDAD, TURNO, INICIO, FIN, PROGRAMADO_POR, PROGRAMADO_EN
    }

    private UUID versionId;
    private BigDecimal cantidadObjetivo;
    private LocalDate fechaObjetivo;
    private UUID lineaId;
    private String prioridad;
    private UUID turnoId;
    private Instant inicioProgramado;
    private Instant finProgramado;
    private UUID programadoPor;
    private Instant programadoEn;

    // Un campo omitido se conserva. Un null explícito limpia un dato opcional.
    @Getter(AccessLevel.NONE)
    private final EnumSet<CampoProgramacion> camposPresentes = EnumSet.noneOf(CampoProgramacion.class);

    public boolean incluye(CampoProgramacion campo) {
        return camposPresentes.contains(campo);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setPrioridad(String prioridad) {
        this.prioridad = prioridad;
        camposPresentes.add(CampoProgramacion.PRIORIDAD);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setTurnoId(UUID turnoId) {
        this.turnoId = turnoId;
        camposPresentes.add(CampoProgramacion.TURNO);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setInicioProgramado(Instant inicioProgramado) {
        this.inicioProgramado = inicioProgramado;
        camposPresentes.add(CampoProgramacion.INICIO);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setFinProgramado(Instant finProgramado) {
        this.finProgramado = finProgramado;
        camposPresentes.add(CampoProgramacion.FIN);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setProgramadoPor(UUID programadoPor) {
        this.programadoPor = programadoPor;
        camposPresentes.add(CampoProgramacion.PROGRAMADO_POR);
    }

    @JsonSetter(nulls = Nulls.SET)
    public void setProgramadoEn(Instant programadoEn) {
        this.programadoEn = programadoEn;
        camposPresentes.add(CampoProgramacion.PROGRAMADO_EN);
    }
}
