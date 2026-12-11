package com.profitability.util;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** Разбор отчётных периодов (месяцы в формате yyyy-MM). */
public final class Periods {

    private static final int MAX_MONTHS = 24;

    private Periods() {
    }

    public record Range(YearMonth from, YearMonth to) {
    }

    public static YearMonth parse(String value) {
        try {
            return YearMonth.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Период должен быть в формате yyyy-MM, например 2026-11: " + value);
        }
    }

    /** По умолчанию: три последних завершённых месяца. */
    public static Range resolve(String from, String to) {
        YearMonth end = (to == null || to.isBlank()) ? YearMonth.now().minusMonths(1) : parse(to);
        YearMonth start = (from == null || from.isBlank()) ? end.minusMonths(2) : parse(from);
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("Начало периода позже его окончания");
        }
        if (ChronoUnit.MONTHS.between(start, end) >= MAX_MONTHS) {
            throw new IllegalArgumentException("Период не может быть длиннее " + MAX_MONTHS + " месяцев");
        }
        return new Range(start, end);
    }
}
