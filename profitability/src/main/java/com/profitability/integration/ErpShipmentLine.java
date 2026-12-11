package com.profitability.integration;

import java.math.BigDecimal;

/** Строка отгрузки из ERP (товар по артикулу). */
public record ErpShipmentLine(String sku, BigDecimal quantity, BigDecimal price, BigDecimal discountPct) {
}
