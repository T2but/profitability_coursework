package com.profitability.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Денежные расчёты: единые правила округления для всего приложения (до 0,01, HALF_UP). */
public final class Money {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Money() {
    }

    public static BigDecimal round2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Сумма строки заказа: кол-во × цена × (1 − скидка/100). */
    public static BigDecimal lineTotal(BigDecimal qty, BigDecimal price, BigDecimal discountPct) {
        BigDecimal factor = BigDecimal.ONE.subtract(discountPct.divide(HUNDRED, 6, RoundingMode.HALF_UP));
        return round2(qty.multiply(price).multiply(factor));
    }

    /** Себестоимость строки: кол-во × себестоимость единицы. */
    public static BigDecimal lineCost(BigDecimal qty, BigDecimal unitCost) {
        return round2(qty.multiply(unitCost));
    }
}
