package com.profitability.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Csv: выгрузка для Excel")
class CsvTest {

    private static String text(Csv csv) {
        return new String(csv.bytes(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("файл начинается с BOM, строки разделяются CRLF")
    void bomAndLineEnding() {
        String s = text(new Csv().row("a", "b"));
        assertThat(s).startsWith("\uFEFF");
        assertThat(s).endsWith("\r\n");
    }

    @Test
    @DisplayName("разделитель «;», запятая в числах, Да/Нет для логических значений, null — пусто")
    void formatsValues() {
        String s = text(new Csv().row("Клиент", new BigDecimal("1.50"), true, false, null));
        assertThat(s).isEqualTo("\uFEFFКлиент;1,50;Да;Нет;\r\n");
    }

    @Test
    @DisplayName("значения с разделителем, кавычкой и переводом строки экранируются")
    void escapes() {
        String s = text(new Csv().row("x;y", "q\"r", "a\nb"));
        assertThat(s).isEqualTo("\uFEFF\"x;y\";\"q\"\"r\";\"a\nb\"\r\n");
    }

    @Test
    @DisplayName("несколько строк накапливаются в порядке добавления")
    void multipleRows() {
        String s = text(new Csv().row("h1", "h2").row(1, 2));
        assertThat(s).isEqualTo("\uFEFFh1;h2\r\n1;2\r\n");
    }
}
