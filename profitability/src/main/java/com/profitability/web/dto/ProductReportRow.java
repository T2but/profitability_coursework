package com.profitability.web.dto;

import java.math.BigDecimal;

public record ProductReportRow(Long productId, String sku, String name, BigDecimal quantity,
                               BigDecimal revenue, BigDecimal cogs, BigDecimal margin, BigDecimal marginPct) {
}
