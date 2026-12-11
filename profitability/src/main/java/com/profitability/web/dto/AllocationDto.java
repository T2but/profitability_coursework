package com.profitability.web.dto;

import java.math.BigDecimal;

public record AllocationDto(Long clientId, String clientName, BigDecimal driverValue,
                            BigDecimal sharePct, BigDecimal allocatedAmount) {
}
