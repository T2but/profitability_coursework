package com.profitability.web.dto;

import java.math.BigDecimal;

/** Статистика заявок на скидки за период создания. approvalRatePct = одобрено / (одобрено + отклонено). */
public record DiscountReportDto(String from, String to, int total, int pending, int approved, int rejected,
                                BigDecimal approvalRatePct, BigDecimal avgDiscountPct,
                                BigDecimal avgProjectedMarginPct, int approvedBelowThreshold) {
}
