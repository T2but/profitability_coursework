package com.profitability.web.dto;

import com.profitability.domain.enums.DriverType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** period: любая дата месяца, сохраняется первый день месяца. */
public record CostPoolRequest(
        @NotBlank @Size(max = 150) String name,
        @NotNull LocalDate period,
        @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull DriverType driverType) {
}
