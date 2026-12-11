package com.profitability.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** deliveryCost: null = 0. */
public record OrderRequest(
        @NotNull Long clientId,
        @NotNull LocalDate orderDate,
        @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal deliveryCost,
        @NotEmpty List<@Valid OrderItemRequest> items) {
}
