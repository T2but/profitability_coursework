package com.profitability.util;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/** Минимальный CSV-писатель для Excel (разделитель «;», запятая в числах, UTF-8 с BOM). */
public final class Csv {

    private final StringBuilder sb = new StringBuilder("﻿");

    public Csv row(Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(';');
            }
            sb.append(format(cells[i]));
        }
        sb.append("\r\n");
        return this;
    }

    public byte[] bytes() {
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String format(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof BigDecimal d) {
            return d.toPlainString().replace('.', ',');
        }
        if (v instanceof Boolean b) {
            return b ? "Да" : "Нет";
        }
        String s = v.toString();
        if (s.contains(";") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
