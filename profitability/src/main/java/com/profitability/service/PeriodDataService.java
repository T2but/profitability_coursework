package com.profitability.service;

import com.profitability.domain.Order;
import com.profitability.domain.OrderItem;
import com.profitability.domain.Payment;
import com.profitability.domain.enums.OrderStatus;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.util.Money;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Сбор исходных данных по клиентам за период: выручка, себестоимость, доставка, число заказов
 * и строк, платежи. Учитываются отгруженные и оплаченные заказы (выручка признаётся при отгрузке).
 */
@Service
@RequiredArgsConstructor
public class PeriodDataService {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final PaymentRepository payments;

    /** Накопитель показателей одного клиента. */
    public static class ClientData {
        public BigDecimal revenue = BigDecimal.ZERO;
        public BigDecimal cogs = BigDecimal.ZERO;
        public BigDecimal delivery = BigDecimal.ZERO;
        public long ordersCount;
        public long linesCount;
        public final List<Payment> payments = new ArrayList<>();
    }

    @Transactional(readOnly = true)
    public Map<Long, ClientData> collect(LocalDate from, LocalDate to) {
        Map<Long, ClientData> result = new LinkedHashMap<>();
        List<Order> list = orders.findByOrderDateBetween(from, to).stream()
                .filter(o -> o.getStatus() == OrderStatus.SHIPPED || o.getStatus() == OrderStatus.PAID)
                .toList();
        if (list.isEmpty()) {
            return result;
        }
        Map<Long, Order> byId = list.stream().collect(Collectors.toMap(Order::getId, o -> o));
        for (Order o : list) {
            ClientData d = result.computeIfAbsent(o.getClient().getId(), k -> new ClientData());
            d.ordersCount++;
            d.delivery = d.delivery.add(o.getDeliveryCost());
        }
        Set<Long> ids = byId.keySet();
        for (OrderItem i : items.findByOrder_IdIn(ids)) {
            ClientData d = result.get(byId.get(i.getOrder().getId()).getClient().getId());
            d.linesCount++;
            d.revenue = d.revenue.add(Money.lineTotal(i.getQuantity(), i.getPrice(), i.getDiscountPct()));
            d.cogs = d.cogs.add(Money.lineCost(i.getQuantity(), i.getUnitCost()));
        }
        for (Payment p : payments.findByOrder_IdIn(ids)) {
            result.get(byId.get(p.getOrder().getId()).getClient().getId()).payments.add(p);
        }
        return result;
    }
}
