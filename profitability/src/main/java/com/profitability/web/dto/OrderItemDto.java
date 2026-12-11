package com.profitability.web.dto;

import java.math.BigDecimal;

public record OrderItemDto(Long id, Long productId, String productSku, String productName,
                           BigDecimal quantity, BigDecimal price, BigDecimal discountPct,
                           BigDecimal unitCost, BigDecimal lineTotal) {
}
