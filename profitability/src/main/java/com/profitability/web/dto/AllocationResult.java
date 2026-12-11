package com.profitability.web.dto;

import java.math.BigDecimal;
import java.util.List;

/** difference = сумма пула − распределено (копейки округления либо вся сумма, если драйвер равен нулю). */
public record AllocationResult(Long poolId, String poolName, String period, String driverType,
                               BigDecimal driverTotal, BigDecimal poolAmount, BigDecimal allocatedTotal,
                               BigDecimal difference, List<AllocationDto> rows) {
}
