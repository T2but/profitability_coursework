package com.profitability.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** allocatedTotal / allocatedClients - итог последнего распределения пула. */
public record CostPoolDto(Long id, String name, LocalDate period, BigDecimal amount, String driverType,
                          BigDecimal allocatedTotal, int allocatedClients) {
}
