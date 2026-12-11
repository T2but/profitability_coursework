package com.profitability.web.dto;

import java.math.BigDecimal;
import java.time.Instant;

/** recommendation: APPROVE, если прогнозная маржа не ниже порога, иначе REJECT. */
public record DiscountDto(Long id, Long clientId, String clientName, Long productId, String productSku,
                          String productName, BigDecimal discountPct, BigDecimal projectedMarginPct,
                          BigDecimal thresholdPct, String recommendation, String status,
                          Long requestedById, String requestedByName, String decidedByName, String comment,
                          Instant createdAt, Instant decidedAt) {
}
