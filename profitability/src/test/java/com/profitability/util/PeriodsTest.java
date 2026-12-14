package com.profitability.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Periods: разбор отчётных периодов yyyy-MM")
class PeriodsTest {

    @Test
    @DisplayName("parse разбирает корректный месяц и обрезает пробелы")
    void parseValid() {
        assertThat(Periods.parse("2026-11")).isEqualTo(YearMonth.of(2026, 11));
        assertThat(Periods.parse(" 2026-05 ")).isEqualTo(YearMonth.of(2026, 5));
    }

    @Test
    @DisplayName("parse отвергает неверный формат")
    void parseInvalid() {
        assertThatThrownBy(() -> Periods.parse("2026-13")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Periods.parse("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Periods.parse("2026/11")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("resolve: явные границы периода сохраняются")
    void resolveExplicit() {
        Periods.Range r = Periods.resolve("2026-09", "2026-11");
        assertThat(r.from()).isEqualTo(YearMonth.of(2026, 9));
        assertThat(r.to()).isEqualTo(YearMonth.of(2026, 11));
    }

    @Test
    @DisplayName("resolve: по умолчанию — три последних завершённых месяца")
    void resolveDefault() {
        YearMonth end = YearMonth.now().minusMonths(1);
        Periods.Range r = Periods.resolve(null, null);
        assertThat(r.to()).isEqualTo(end);
        assertThat(r.from()).isEqualTo(end.minusMonths(2));
        Periods.Range blank = Periods.resolve(" ", "");
        assertThat(blank).isEqualTo(r);
    }

    @Test
    @DisplayName("resolve: если задан только конец, начало — за два месяца до него")
    void resolveOnlyEnd() {
        Periods.Range r = Periods.resolve(null, "2026-02");
        assertThat(r.from()).isEqualTo(YearMonth.of(2025, 12));
        assertThat(r.to()).isEqualTo(YearMonth.of(2026, 2));
    }

    @Test
    @DisplayName("resolve: начало позже конца — ошибка")
    void resolveReversed() {
        assertThatThrownBy(() -> Periods.resolve("2026-11", "2026-09"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("resolve: период не длиннее 24 месяцев")
    void resolveTooLong() {
        assertThat(Periods.resolve("2020-01", "2021-12").from()).isEqualTo(YearMonth.of(2020, 1));
        assertThatThrownBy(() -> Periods.resolve("2020-01", "2022-01"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
