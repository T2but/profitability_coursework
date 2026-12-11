package com.profitability.web.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record PortfolioSummaryDto(String from, String to, BigDecimal annualRate,
                                  BigDecimal revenue, BigDecimal grossMargin, BigDecimal abcCost,
                                  BigDecimal receivablesCost, BigDecimal netProfit, BigDecimal profitabilityPct,
                                  int clientsCount, int lossClientsCount, Map<String, Long> classCounts,
                                  List<ProfitabilityDto> topProfitable, List<ProfitabilityDto> topLoss,
                                  List<MonthPointDto> monthly) {
}
