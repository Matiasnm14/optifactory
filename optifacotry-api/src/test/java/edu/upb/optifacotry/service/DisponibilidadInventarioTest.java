package edu.upb.optifacotry.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class DisponibilidadInventarioTest {
    @Test
    void descuentaElCruceSoloUnaVezConCantidadesDecimales() {
        var saldo = DisponibilidadInventario.calcular(n("100.50"), n("30.25"), n("20.75"), n("10.50"));

        assertThat(saldo.disponibles()).isEqualByComparingTo("60.00");
        assertThat(saldo.deficit()).isZero();
    }

    @Test
    void descuentaAmbasCantidadesCuandoSonDisjuntas() {
        var saldo = DisponibilidadInventario.calcular(n("100"), n("30"), n("20"), n("0"));

        assertThat(saldo.disponibles()).isEqualByComparingTo("50");
    }

    @Test
    void muestraDeficitSinOfrecerDisponibilidadNegativa() {
        var saldo = DisponibilidadInventario.calcular(n("15"), n("10"), n("10"), n("0"));

        assertThat(saldo.disponibles()).isZero();
        assertThat(saldo.deficit()).isEqualByComparingTo("5");
    }

    @Test
    void rechazaCrucesImposiblesODesconocidos() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DisponibilidadInventario.calcular(n("100"), n("30"), n("20"), n("21")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DisponibilidadInventario.calcular(n("100"), n("30"), n("20"), null));
    }

    private static BigDecimal n(String cantidad) {
        return new BigDecimal(cantidad);
    }
}
