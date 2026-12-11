package com.profitability.web.dto;

import java.math.BigDecimal;
import java.util.List;

/** Результат симуляции скидки: расчёт для запрошенного значения, порог, максимально допустимая скидка и кривая. */
public record SimulationDto(Long clientId, Long productId, String productName, BigDecimal basePrice,
                            BigDecimal unitCost, BigDecimal discountPct, BigDecimal priceAfterDiscount,
                            BigDecimal marginPct, BigDecimal thresholdPct, String recommendation,
                            BigDecimal maxDiscountPct, List<Point> curve) {

    public record Point(BigDecimal discountPct, BigDecimal priceAfterDiscount, BigDecimal marginPct) {
    }
}
