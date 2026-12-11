package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.CostAllocation;
import com.profitability.domain.Payment;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostAllocationRepository;
import com.profitability.security.AccessGuard;
import com.profitability.util.Money;
import com.profitability.util.Periods;
import com.profitability.web.dto.ClientProfitabilityDto;
import com.profitability.web.dto.MonthPointDto;
import com.profitability.web.dto.PortfolioSummaryDto;
import com.profitability.web.dto.ProfitabilityDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Расчёт рентабельности клиентов (блок-схема 3):
 * валовая маржа = выручка − себестоимость − доставка;
 * чистая прибыль = маржа − ABC-затраты − стоимость дебиторки;
 * стоимость дебиторки = Σ сумма платежа × ставка × дни просрочки / 365.
 * Затем клиенты классифицируются по Парето (A/B/C) по вкладу в положительную прибыль.
 */
@Service
@RequiredArgsConstructor
public class ProfitabilityService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DAYS_IN_YEAR = BigDecimal.valueOf(365);
    private static final BigDecimal CLASS_A_LIMIT = BigDecimal.valueOf(80);
    private static final BigDecimal CLASS_B_LIMIT = BigDecimal.valueOf(95);

    private final PeriodDataService periodData;
    private final CostAllocationRepository allocations;
    private final ClientRepository clients;
    private final AccessGuard guard;

    /** Годовая ставка стоимости денег по умолчанию (0,18 = 18 %). */
    @Value("${app.finance.annual-rate:0.18}")
    private BigDecimal defaultRate;

    @Transactional(readOnly = true)
    public List<ProfitabilityDto> clients(String from, String to, BigDecimal rate, Boolean onlyLoss,
                                          String abcClass, String q, String sort) {
        Periods.Range range = Periods.resolve(from, to);
        String like = (q == null || q.isBlank()) ? null : q.trim().toLowerCase();
        String cls = (abcClass == null || abcClass.isBlank()) ? null : abcClass.trim().toUpperCase();
        List<ProfitabilityDto> rows = visible(calculate(range.from(), range.to(), rate)).stream()
                .filter(r -> onlyLoss == null || !onlyLoss || r.loss())
                .filter(r -> cls == null || cls.equals(r.abcClass()))
                .filter(r -> like == null || r.clientName().toLowerCase().contains(like))
                .toList();
        return rows.stream().sorted(comparator(sort)).toList();
    }

    @Transactional(readOnly = true)
    public ClientProfitabilityDto detail(Long clientId, String from, String to, BigDecimal rate) {
        Client client = clients.findById(clientId)
                .orElseThrow(() -> new NotFoundException("Клиент не найден: " + clientId));
        guard.checkClient(client);
        Periods.Range range = Periods.resolve(from, to);
        BigDecimal r = effectiveRate(rate);
        ProfitabilityDto total = calculate(range.from(), range.to(), r).stream()
                .filter(x -> x.clientId().equals(clientId)).findFirst()
                .orElseGet(() -> row(client, new PeriodDataService.ClientData(), BigDecimal.ZERO, r, LocalDate.now())
                        .withAbcClass("C"));
        List<MonthPointDto> monthly = new ArrayList<>();
        for (YearMonth ym = range.from(); !ym.isAfter(range.to()); ym = ym.plusMonths(1)) {
            ProfitabilityDto m = calculate(ym, ym, r).stream()
                    .filter(x -> x.clientId().equals(clientId)).findFirst().orElse(null);
            monthly.add(new MonthPointDto(ym.toString(),
                    m == null ? Money.round2(BigDecimal.ZERO) : m.revenue(),
                    m == null ? Money.round2(BigDecimal.ZERO) : m.netProfit()));
        }
        return new ClientProfitabilityDto(total, monthly);
    }

    @Transactional(readOnly = true)
    public PortfolioSummaryDto summary(String from, String to, BigDecimal rate) {
        Periods.Range range = Periods.resolve(from, to);
        BigDecimal r = effectiveRate(rate);
        List<ProfitabilityDto> rows = visible(calculate(range.from(), range.to(), r));

        BigDecimal revenue = sum(rows, ProfitabilityDto::revenue);
        BigDecimal margin = sum(rows, ProfitabilityDto::grossMargin);
        BigDecimal abc = sum(rows, ProfitabilityDto::abcCost);
        BigDecimal rec = sum(rows, ProfitabilityDto::receivablesCost);
        BigDecimal net = sum(rows, ProfitabilityDto::netProfit);

        Map<String, Long> classes = new LinkedHashMap<>();
        classes.put("A", 0L);
        classes.put("B", 0L);
        classes.put("C", 0L);
        rows.forEach(x -> classes.merge(x.abcClass(), 1L, Long::sum));

        List<ProfitabilityDto> top = rows.stream().filter(x -> x.netProfit().signum() > 0)
                .sorted(Comparator.comparing(ProfitabilityDto::netProfit).reversed()).limit(5).toList();
        List<ProfitabilityDto> worst = rows.stream().filter(ProfitabilityDto::loss)
                .sorted(Comparator.comparing(ProfitabilityDto::netProfit)).limit(5).toList();

        List<MonthPointDto> monthly = new ArrayList<>();
        for (YearMonth ym = range.from(); !ym.isAfter(range.to()); ym = ym.plusMonths(1)) {
            List<ProfitabilityDto> m = visible(calculate(ym, ym, r));
            monthly.add(new MonthPointDto(ym.toString(), sum(m, ProfitabilityDto::revenue),
                    sum(m, ProfitabilityDto::netProfit)));
        }
        return new PortfolioSummaryDto(range.from().toString(), range.to().toString(), r, revenue, margin, abc,
                rec, net, percent(net, revenue), rows.size(), (int) rows.stream().filter(ProfitabilityDto::loss).count(),
                classes, top, worst, monthly);
    }

    // ------------------------------------------------------------------ расчёт

    /** Показатели всех клиентов за месяцы from..to с классами по Парето (без ограничения по менеджеру). */
    private List<ProfitabilityDto> calculate(YearMonth from, YearMonth to, BigDecimal rate) {
        BigDecimal r = effectiveRate(rate);
        LocalDate start = from.atDay(1);
        LocalDate end = to.atEndOfMonth();
        LocalDate today = LocalDate.now();

        Map<Long, PeriodDataService.ClientData> data = periodData.collect(start, end);
        Map<Long, BigDecimal> abc = new HashMap<>();
        for (CostAllocation a : allocations.findByPool_PeriodBetween(start, end)) {
            abc.merge(a.getClient().getId(), a.getAllocatedAmount(), BigDecimal::add);
        }
        Set<Long> ids = new LinkedHashSet<>(data.keySet());
        ids.addAll(abc.keySet());
        Map<Long, Client> byId = new HashMap<>();
        clients.findAllById(ids).forEach(c -> byId.put(c.getId(), c));

        List<ProfitabilityDto> rows = new ArrayList<>();
        for (Long id : ids) {
            Client c = byId.get(id);
            if (c == null) {
                continue;
            }
            PeriodDataService.ClientData d = data.getOrDefault(id, new PeriodDataService.ClientData());
            rows.add(row(c, d, abc.getOrDefault(id, BigDecimal.ZERO), r, today));
        }
        Map<Long, String> classes = pareto(rows);
        return rows.stream().map(x -> x.withAbcClass(classes.get(x.clientId()))).toList();
    }

    private ProfitabilityDto row(Client c, PeriodDataService.ClientData d, BigDecimal abcCost,
                                 BigDecimal rate, LocalDate today) {
        BigDecimal revenue = Money.round2(d.revenue);
        BigDecimal cogs = Money.round2(d.cogs);
        BigDecimal delivery = Money.round2(d.delivery);
        BigDecimal margin = revenue.subtract(cogs).subtract(delivery);
        BigDecimal abc = Money.round2(abcCost);
        BigDecimal receivables = receivablesCost(d.payments, rate, today);
        BigDecimal net = margin.subtract(abc).subtract(receivables);
        return new ProfitabilityDto(c.getId(), c.getName(), c.getSegment().name(), c.getManager().getId(),
                revenue, cogs, delivery, margin, abc, receivables, net, percent(net, revenue),
                net.signum() < 0, null);
    }

    /** Σ сумма × ставка × дни просрочки / 365 по платежам с просрочкой. */
    private static BigDecimal receivablesCost(List<Payment> payments, BigDecimal rate, LocalDate today) {
        BigDecimal cost = BigDecimal.ZERO;
        for (Payment p : payments) {
            long days = overdueDays(p, today);
            if (days > 0) {
                cost = cost.add(p.getAmount().multiply(rate).multiply(BigDecimal.valueOf(days))
                        .divide(DAYS_IN_YEAR, 6, RoundingMode.HALF_UP));
            }
        }
        return Money.round2(cost);
    }

    private static long overdueDays(Payment p, LocalDate today) {
        LocalDate until = p.getPaidDate() != null ? p.getPaidDate() : today;
        return Math.max(0, ChronoUnit.DAYS.between(p.getDueDate(), until));
    }

    /**
     * Классификация Парето по вкладу в положительную прибыль: A - пока накопленная доля до клиента < 80 %,
     * B - < 95 %, остальные C. Убыточные и нулевые клиенты - класс C.
     */
    private static Map<Long, String> pareto(List<ProfitabilityDto> rows) {
        Map<Long, String> result = new HashMap<>();
        List<ProfitabilityDto> positive = rows.stream().filter(x -> x.netProfit().signum() > 0)
                .sorted(Comparator.comparing(ProfitabilityDto::netProfit).reversed()).toList();
        BigDecimal totalPositive = sum(positive, ProfitabilityDto::netProfit);
        BigDecimal cumulative = BigDecimal.ZERO;
        for (ProfitabilityDto x : positive) {
            BigDecimal before = cumulative.multiply(HUNDRED).divide(totalPositive, 4, RoundingMode.HALF_UP);
            result.put(x.clientId(), before.compareTo(CLASS_A_LIMIT) < 0 ? "A"
                    : before.compareTo(CLASS_B_LIMIT) < 0 ? "B" : "C");
            cumulative = cumulative.add(x.netProfit());
        }
        rows.forEach(x -> result.putIfAbsent(x.clientId(), "C"));
        return result;
    }

    // ------------------------------------------------------------------ вспомогательное

    private List<ProfitabilityDto> visible(List<ProfitabilityDto> rows) {
        Long manager = guard.managerFilter();
        return manager == null ? rows : rows.stream().filter(x -> manager.equals(x.managerId())).toList();
    }

    private BigDecimal effectiveRate(BigDecimal rate) {
        BigDecimal r = rate == null ? defaultRate : rate;
        if (r.signum() < 0 || r.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Ставка должна быть в диапазоне 0..1 (например, 0.18 = 18 %)");
        }
        return r;
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        if (whole.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return part.multiply(HUNDRED).divide(whole, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal sum(List<ProfitabilityDto> rows, java.util.function.Function<ProfitabilityDto, BigDecimal> f) {
        return rows.stream().map(f).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    private static Comparator<ProfitabilityDto> comparator(String sort) {
        String spec = (sort == null || sort.isBlank()) ? "netProfit,desc" : sort;
        String[] parts = spec.split(",");
        String key = parts[0].trim();
        Comparator<ProfitabilityDto> cmp = switch (key) {
            case "netProfit" -> Comparator.comparing(ProfitabilityDto::netProfit);
            case "revenue" -> Comparator.comparing(ProfitabilityDto::revenue);
            case "grossMargin" -> Comparator.comparing(ProfitabilityDto::grossMargin);
            case "abcCost" -> Comparator.comparing(ProfitabilityDto::abcCost);
            case "profitabilityPct" -> Comparator.comparing(ProfitabilityDto::profitabilityPct);
            case "name" -> Comparator.comparing(ProfitabilityDto::clientName, String.CASE_INSENSITIVE_ORDER);
            default -> throw new IllegalArgumentException("Недопустимое поле сортировки: " + key
                    + " (netProfit, revenue, grossMargin, abcCost, profitabilityPct, name)");
        };
        boolean desc = parts.length > 1 ? "desc".equalsIgnoreCase(parts[1].trim()) : !"name".equals(key);
        return desc ? cmp.reversed() : cmp;
    }
}
