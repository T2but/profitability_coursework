package com.profitability.web.dto;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Период отгрузок для импорта из ERP (даты включительно, не более 93 дней). */
public record ImportRequest(@NotNull LocalDate from, @NotNull LocalDate to) {
}
