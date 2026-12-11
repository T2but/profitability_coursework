package com.profitability.web.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Заявка на скидку или её симуляция. basePrice (цена до скидки) необязательна: по умолчанию берётся
 * цена последней продажи этого товара клиенту, а при её отсутствии - последняя продажа товара любому клиенту.
 */
public record DiscountForm(
        @NotNull Long clientId,
        @NotNull Long productId,
        @NotNull @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal discountPct,
        @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal basePrice) {
}
