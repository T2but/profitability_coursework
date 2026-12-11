package com.profitability.web;

import com.profitability.service.ProfitabilityService;
import com.profitability.web.dto.ClientProfitabilityDto;
import com.profitability.web.dto.PortfolioSummaryDto;
import com.profitability.web.dto.ProfitabilityDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * Рентабельность клиентов. Период задаётся месяцами from/to (yyyy-MM); по умолчанию - три последних
 * завершённых месяца. rate - годовая ставка стоимости денег (0.18 = 18 %), по умолчанию из настроек.
 * Менеджер по продажам видит только своих клиентов.
 */
@RestController
@RequestMapping("/api/profitability")
@RequiredArgsConstructor
public class ProfitabilityController {

    private final ProfitabilityService profitability;

    /** sort = netProfit | revenue | grossMargin | abcCost | profitabilityPct | name (+ ,asc|desc); abcClass = A|B|C. */
    @GetMapping("/clients")
    public List<ProfitabilityDto> clients(@RequestParam(required = false) String from,
                                          @RequestParam(required = false) String to,
                                          @RequestParam(required = false) BigDecimal rate,
                                          @RequestParam(required = false) Boolean onlyLoss,
                                          @RequestParam(required = false) String abcClass,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(required = false) String sort) {
        return profitability.clients(from, to, rate, onlyLoss, abcClass, q, sort);
    }

    @GetMapping("/clients/{id}")
    public ClientProfitabilityDto client(@PathVariable Long id,
                                         @RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to,
                                         @RequestParam(required = false) BigDecimal rate) {
        return profitability.detail(id, from, to, rate);
    }

    /** Сводка по портфелю: итоги, классы Парето, топ прибыльных и убыточных, динамика по месяцам. */
    @GetMapping("/summary")
    public PortfolioSummaryDto summary(@RequestParam(required = false) String from,
                                       @RequestParam(required = false) String to,
                                       @RequestParam(required = false) BigDecimal rate) {
        return profitability.summary(from, to, rate);
    }
}
