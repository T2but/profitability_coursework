package com.profitability.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Money: денежные расчёты и округление")
class MoneyTest {

    @Test
    @DisplayName("round2 округляет до копеек по правилу HALF_UP")
    void round2HalfUp() {
        assertThat(Money.round2(new BigDecimal("1.005"))).isEqualByComparingTo("1.01");
        assertThat(Money.round2(new BigDecimal("2.344"))).isEqualByComparingTo("2.34");
        assertThat(Money.round2(new BigDecimal("2.345"))).isEqualByComparingTo("2.35");
        assertThat(Money.round2(new BigDecimal("-1.005"))).isEqualByComparingTo("-1.01");
        assertThat(Money.round2(new BigDecimal("7")).scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("lineTotal: количество × цена × (1 − скидка/100)")
    void lineTotal() {
        assertThat(Money.lineTotal(new BigDecimal("10"), new BigDecimal("100.00"), new BigDecimal("10.00")))
                .isEqualByComparingTo("900.00");
        assertThat(Money.lineTotal(new BigDecimal("3"), new BigDecimal("33.33"), BigDecimal.ZERO))
                .isEqualByComparingTo("99.99");
        assertThat(Money.lineTotal(new BigDecimal("2.5"), new BigDecimal("19.99"), new BigDecimal("12.50")))
                .isEqualByComparingTo("43.73");
    }

    @Test
    @DisplayName("lineTotal: скидка 100 % даёт нулевую сумму")
    void lineTotalFullDiscount() {
        assertThat(Money.lineTotal(BigDecimal.ONE, new BigDecimal("100.00"), new BigDecimal("100")))
                .isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("lineCost: количество × себестоимость единицы")
    void lineCost() {
        assertThat(Money.lineCost(new BigDecimal("10"), new BigDecimal("60.00"))).isEqualByComparingTo("600.00");
        assertThat(Money.lineCost(new BigDecimal("3"), new BigDecimal("33.333"))).isEqualByComparingTo("100.00");
        assertThat(Money.lineCost(new BigDecimal("0.5"), new BigDecimal("0.01"))).isEqualByComparingTo("0.01");
    }
}
