package com.profitability.service;

import com.profitability.domain.DiscountRequest;
import com.profitability.domain.Order;
import com.profitability.domain.OrderItem;
import com.profitability.domain.Payment;
import com.profitability.domain.enums.OrderStatus;
import com.profitability.domain.enums.RequestStatus;
import com.profitability.repository.DiscountRequestRepository;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.security.AccessGuard;
import com.profitability.util.Csv;
import com.profitability.util.Money;
import com.profitability.util.Periods;
import com.profitability.web.dto.DiscountReportDto;
import com.profitability.web.dto.ProductReportRow;
import com.profitability.web.dto.ProfitabilityDto;
import com.profitability.web.dto.ReceivablesReportDto;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Аналитические отчёты и выгрузки в CSV. Менеджер по продажам видит только данные своих клиентов. */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String[] BUCKETS = {"Не просрочено", "1–30 дней", "31–60 дней", "61–90 дней", "Более 90 дней"};

    private final ProfitabilityService profitability;
    private final PaymentRepository payments;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final DiscountRequestRepository discountRequests;
    private final AccessGuard guard;

    @Value("${app.finance.min-margin-pct:10}")
    private BigDecimal minMargin;

    // ------------------------------------------------------------------ дебиторка

    /** Возрастной анализ неоплаченных платежей на дату asOf (по умолчанию сегодня). */
    @Transactional(readOnly = true)
    public ReceivablesReportDto receivables(LocalDate asOf) {
        LocalDate date = asOf == null ? LocalDate.now() : asOf;
        Long manager = guard.managerFilter();
        BigDecimal[] amounts = new BigDecimal[BUCKETS.length];
        int[] counts = new int[BUCKETS.length];
        for (int i = 0; i < amounts.length; i++) {
            amounts[i] = BigDecimal.ZERO.setScale(2);
        }
        Map<Long, Acc> byClient = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        BigDecimal overdueTotal = BigDecimal.ZERO.setScale(2);

        for (Payment p : payments.findByPaidDateIsNull()) {
            var client = p.getOrder().getClient();
            if (manager != null && !manager.equals(client.getManager().getId())) {
                continue;
            }
            long days = ChronoUnit.DAYS.between(p.getDueDate(), date);
            int b = days <= 0 ? 0 : days <= 30 ? 1 : days <= 60 ? 2 : days <= 90 ? 3 : 4;
            amounts[b] = amounts[b].add(p.getAmount());
            counts[b]++;
            total = total.add(p.getAmount());
            Acc acc = byClient.computeIfAbsent(client.getId(), k -> new Acc(client.getName()));
            acc.total = acc.total.add(p.getAmount());
            acc.payments++;
            if (days > 0) {
                overdueTotal = overdueTotal.add(p.getAmount());
                acc.overdue = acc.overdue.add(p.getAmount());
                acc.maxDays = Math.max(acc.maxDays, days);
            }
        }
        List<ReceivablesReportDto.Bucket> buckets = new ArrayList<>();
        for (int i = 0; i < BUCKETS.length; i++) {
            buckets.add(new ReceivablesReportDto.Bucket(BUCKETS[i], amounts[i], counts[i]));
        }
        List<ReceivablesReportDto.ClientRow> rows = byClient.entrySet().stream()
                .map(e -> new ReceivablesReportDto.ClientRow(e.getKey(), e.getValue().name, e.getValue().total,
                        e.getValue().overdue, e.getValue().maxDays, e.getValue().payments))
                .sorted(Comparator.comparing(ReceivablesReportDto.ClientRow::overdue).reversed())
                .toList();
        return new ReceivablesReportDto(date, total, overdueTotal, buckets, rows);
    }

    private static class Acc {
        final String name;
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        BigDecimal overdue = BigDecimal.ZERO.setScale(2);
        long maxDays;
        int payments;

        Acc(String name) {
            this.name = name;
        }
    }

    // ------------------------------------------------------------------ товары

    /** Маржинальность товаров по отгруженным и оплаченным заказам за период (месяцы yyyy-MM). */
    @Transactional(readOnly = true)
    public List<ProductReportRow> products(String from, String to) {
        Periods.Range range = Periods.resolve(from, to);
        Long manager = guard.managerFilter();
        List<Order> list = orders.findByOrderDateBetween(range.from().atDay(1), range.to().atEndOfMonth()).stream()
                .filter(o -> o.getStatus() == OrderStatus.SHIPPED || o.getStatus() == OrderStatus.PAID)
                .filter(o -> manager == null || manager.equals(o.getClient().getManager().getId()))
                .toList();
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, ProductAcc> acc = new HashMap<>();
        for (OrderItem i : items.findByOrder_IdIn(list.stream().map(Order::getId).toList())) {
            ProductAcc a = acc.computeIfAbsent(i.getProduct().getId(),
                    k -> new ProductAcc(i.getProduct().getSku(), i.getProduct().getName()));
            a.quantity = a.quantity.add(i.getQuantity());
            a.revenue = a.revenue.add(Money.lineTotal(i.getQuantity(), i.getPrice(), i.getDiscountPct()));
            a.cogs = a.cogs.add(Money.lineCost(i.getQuantity(), i.getUnitCost()));
        }
        return acc.entrySet().stream().map(e -> {
            ProductAcc a = e.getValue();
            BigDecimal margin = a.revenue.subtract(a.cogs);
            BigDecimal pct = a.revenue.signum() > 0
                    ? margin.multiply(HUNDRED).divide(a.revenue, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2);
            return new ProductReportRow(e.getKey(), a.sku, a.name, a.quantity, a.revenue, a.cogs, margin, pct);
        }).sorted(Comparator.comparing(ProductReportRow::margin).reversed()).toList();
    }

    private static class ProductAcc {
        final String sku;
        final String name;
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal cogs = BigDecimal.ZERO;

        ProductAcc(String sku, String name) {
            this.sku = sku;
            this.name = name;
        }
    }

    // ------------------------------------------------------------------ скидки

    @Transactional(readOnly = true)
    public DiscountReportDto discounts(String from, String to) {
        Periods.Range range = Periods.resolve(from, to);
        Long manager = guard.managerFilter();
        ZoneId zone = ZoneId.systemDefault();
        var start = range.from().atDay(1).atStartOfDay(zone).toInstant();
        var end = range.to().plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
        List<DiscountRequest> list = discountRequests.findAll().stream()
                .filter(r -> !r.getCreatedAt().isBefore(start) && r.getCreatedAt().isBefore(end))
                .filter(r -> manager == null || manager.equals(r.getClient().getManager().getId()))
                .toList();
        Map<RequestStatus, Long> by = list.stream()
                .collect(Collectors.groupingBy(DiscountRequest::getStatus, Collectors.counting()));
        int approved = by.getOrDefault(RequestStatus.APPROVED, 0L).intValue();
        int rejected = by.getOrDefault(RequestStatus.REJECTED, 0L).intValue();
        int pending = by.getOrDefault(RequestStatus.PENDING, 0L).intValue();
        BigDecimal rate = approved + rejected == 0 ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(approved).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(approved + rejected), 2, RoundingMode.HALF_UP);
        int below = (int) list.stream().filter(r -> r.getStatus() == RequestStatus.APPROVED
                && r.getProjectedMarginPct().compareTo(minMargin) < 0).count();
        return new DiscountReportDto(range.from().toString(), range.to().toString(), list.size(), pending,
                approved, rejected, rate,
                average(list.stream().map(DiscountRequest::getRequestedDiscountPct).toList()),
                average(list.stream().map(DiscountRequest::getProjectedMarginPct).toList()), below);
    }

    private static BigDecimal average(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ CSV

    public byte[] profitabilityCsv(String from, String to, BigDecimal rate) {
        Csv csv = new Csv().row("Клиент", "Сегмент", "Выручка", "Себестоимость", "Доставка", "Валовая маржа",
                "Затраты ABC", "Стоимость дебиторки", "Чистая прибыль", "Рентабельность, %", "Класс", "Убыточный");
        for (ProfitabilityDto r : profitability.clients(from, to, rate, null, null, null, "netProfit,desc")) {
            csv.row(r.clientName(), r.segment(), r.revenue(), r.cogs(), r.delivery(), r.grossMargin(),
                    r.abcCost(), r.receivablesCost(), r.netProfit(), r.profitabilityPct(), r.abcClass(), r.loss());
        }
        return csv.bytes();
    }

    public byte[] receivablesCsv(LocalDate asOf) {
        ReceivablesReportDto report = receivables(asOf);
        Csv csv = new Csv().row("Клиент", "Задолженность", "Просрочено", "Макс. просрочка, дней", "Платежей");
        for (ReceivablesReportDto.ClientRow r : report.clients()) {
            csv.row(r.clientName(), r.total(), r.overdue(), r.maxOverdueDays(), r.payments());
        }
        csv.row("ИТОГО", report.total(), report.overdueTotal(), "", "");
        return csv.bytes();
    }
}
