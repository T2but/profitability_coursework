package com.erp.emulator.dto;

import java.math.BigDecimal;

public record ShipmentLineDto(String sku, BigDecimal quantity, BigDecimal price, BigDecimal discountPct) {
}
