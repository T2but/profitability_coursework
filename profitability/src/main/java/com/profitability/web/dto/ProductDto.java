package com.profitability.web.dto;

import java.math.BigDecimal;

public record ProductDto(Long id, String sku, String name, String unit, BigDecimal unitCost) {
}
