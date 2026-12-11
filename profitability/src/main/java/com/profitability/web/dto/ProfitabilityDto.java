package com.profitability.web.dto;

import java.math.BigDecimal;

/**
 * Показатели рентабельности клиента за период.
 * grossMargin = revenue - cogs - delivery; netProfit = grossMargin - abcCost - receivablesCost;
 * profitabilityPct = netProfit / revenue * 100 (0, если выручки нет); abcClass - класс по Парето (A/B/C).
 */
public record ProfitabilityDto(Long clientId, String clientName, String segment, Long managerId,
                               BigDecimal revenue, BigDecimal cogs, BigDecimal delivery,
                               BigDecimal grossMargin, BigDecimal abcCost, BigDecimal receivablesCost,
                               BigDecimal netProfit, BigDecimal profitabilityPct, boolean loss,
                               String abcClass) {

    public ProfitabilityDto withAbcClass(String cls) {
        return new ProfitabilityDto(clientId, clientName, segment, managerId, revenue, cogs, delivery,
                grossMargin, abcCost, receivablesCost, netProfit, profitabilityPct, loss, cls);
    }
}
