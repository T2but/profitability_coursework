package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.Order;
import com.profitability.domain.OrderItem;
import com.profitability.domain.Payment;
import com.profitability.domain.Product;
import com.profitability.domain.enums.OrderStatus;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.repository.ProductRepository;
import com.profitability.security.AccessGuard;
import com.profitability.util.Money;
import com.profitability.util.Paging;
import com.profitability.web.dto.OrderDto;
import com.profitability.web.dto.OrderItemDto;
import com.profitability.web.dto.OrderItemRequest;
import com.profitability.web.dto.OrderRequest;
import com.profitability.web.dto.PageResponse;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Заказы и их жизненный цикл: NEW → SHIPPED → PAID, отмена из NEW/SHIPPED.
 * Все операции, затрагивающие несколько таблиц, выполняются в одной транзакции.
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Map<String, String> SORT = Map.of(
            "id", "id", "date", "orderDate", "status", "status", "client", "client.name");

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final PaymentRepository payments;
    private final ProductRepository products;
    private final ClientService clientService;
    private final AccessGuard guard;

    @Transactional(readOnly = true)
    public PageResponse<OrderDto> search(Long clientId, OrderStatus status, LocalDate from, LocalDate to,
                                         Integer page, Integer size, String sort) {
        Long manager = guard.managerFilter();
        Specification<Order> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (clientId != null) {
                p.add(cb.equal(root.get("client").get("id"), clientId));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (from != null) {
                p.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("orderDate"), from));
            }
            if (to != null) {
                p.add(cb.lessThanOrEqualTo(root.<LocalDate>get("orderDate"), to));
            }
            if (manager != null) {
                p.add(cb.equal(root.get("client").get("manager").get("id"), manager));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Order> result = orders.findAll(spec, Paging.request(page, size, sort, SORT, "date,desc"));
        Map<Long, BigDecimal> totals = totals(result.getContent().stream().map(Order::getId).toList());
        return PageResponse.of(result, o -> toDto(o, totals.getOrDefault(o.getId(), BigDecimal.ZERO), null));
    }

    @Transactional(readOnly = true)
    public OrderDto get(Long id) {
        return detail(accessible(id));
    }

    @Transactional
    public OrderDto create(OrderRequest r) {
        Client client = clientService.accessible(r.clientId());
        if (!client.isActive()) {
            throw new BusinessRuleException("Клиент отключён, оформление заказов невозможно");
        }
        Order o = new Order();
        o.setClient(client);
        o.setOrderDate(r.orderDate());
        o.setDeliveryCost(r.deliveryCost() == null ? BigDecimal.ZERO : r.deliveryCost());
        o.setStatus(OrderStatus.NEW);
        orders.save(o);
        addItems(o, r.items());
        return detail(o);
    }

    /** Редактировать можно только новый заказ; список строк заменяется целиком. */
    @Transactional
    public OrderDto update(Long id, OrderRequest r) {
        Order o = accessible(id);
        requireStatus(o, OrderStatus.NEW, "Редактировать можно только заказ в статусе NEW");
        if (!o.getClient().getId().equals(r.clientId())) {
            throw new IllegalArgumentException("Нельзя сменить клиента в существующем заказе");
        }
        o.setOrderDate(r.orderDate());
        o.setDeliveryCost(r.deliveryCost() == null ? BigDecimal.ZERO : r.deliveryCost());
        orders.save(o);
        items.deleteByOrder_Id(id);
        items.flush();
        addItems(o, r.items());
        return detail(o);
    }

    /**
     * Отгрузка: заказ NEW → SHIPPED и создание платежа на сумму заказа со сроком
     * «дата заказа + отсрочка клиента». Обе операции атомарны.
     */
    @Transactional
    public OrderDto ship(Long id) {
        Order o = accessible(id);
        requireStatus(o, OrderStatus.NEW, "Отгрузить можно только заказ в статусе NEW");
        List<OrderItem> lines = items.findByOrder_Id(id);
        BigDecimal total = sum(lines);
        if (total.signum() <= 0) {
            throw new BusinessRuleException("Сумма заказа должна быть больше нуля");
        }
        o.setStatus(OrderStatus.SHIPPED);
        orders.save(o);
        Payment p = new Payment();
        p.setOrder(o);
        p.setAmount(total);
        p.setDueDate(o.getOrderDate().plusDays(o.getClient().getPaymentTermsDays()));
        payments.save(p);
        return detail(o);
    }

    /** Отмена возможна, если нет поступивших платежей; неоплаченные платежи удаляются. */
    @Transactional
    public OrderDto cancel(Long id) {
        Order o = accessible(id);
        if (o.getStatus() != OrderStatus.NEW && o.getStatus() != OrderStatus.SHIPPED) {
            throw new BusinessRuleException("Отменить можно заказ только в статусе NEW или SHIPPED");
        }
        List<Payment> list = payments.findByOrder_Id(id);
        if (list.stream().anyMatch(p -> p.getPaidDate() != null)) {
            throw new BusinessRuleException("По заказу уже есть поступившие платежи, отмена невозможна");
        }
        payments.deleteAll(list);
        o.setStatus(OrderStatus.CANCELLED);
        orders.save(o);
        return detail(o);
    }

    /** Заказ с проверкой доступа к его клиенту. */
    Order accessible(Long id) {
        Order o = orders.findById(id).orElseThrow(() -> new NotFoundException("Заказ не найден: " + id));
        guard.checkClient(o.getClient());
        return o;
    }

    private void addItems(Order o, List<OrderItemRequest> requests) {
        Set<Long> ids = new HashSet<>();
        for (OrderItemRequest ir : requests) {
            if (!ids.add(ir.productId())) {
                throw new IllegalArgumentException("Товар " + ir.productId() + " указан в заказе несколько раз");
            }
        }
        Map<Long, Product> found = new HashMap<>();
        products.findAllById(ids).forEach(p -> found.put(p.getId(), p));
        List<OrderItem> created = new ArrayList<>();
        for (OrderItemRequest ir : requests) {
            Product p = found.get(ir.productId());
            if (p == null) {
                throw new NotFoundException("Товар не найден: " + ir.productId());
            }
            OrderItem it = new OrderItem();
            it.setOrder(o);
            it.setProduct(p);
            it.setQuantity(ir.quantity());
            it.setPrice(ir.price());
            it.setDiscountPct(ir.discountPct() == null ? BigDecimal.ZERO : ir.discountPct());
            it.setUnitCost(p.getUnitCost()); // снимок себестоимости на момент продажи
            created.add(it);
        }
        items.saveAll(created);
    }

    private static void requireStatus(Order o, OrderStatus expected, String message) {
        if (o.getStatus() != expected) {
            throw new BusinessRuleException(message + " (сейчас " + o.getStatus() + ")");
        }
    }

    private Map<Long, BigDecimal> totals(Collection<Long> orderIds) {
        Map<Long, BigDecimal> totals = new HashMap<>();
        if (orderIds.isEmpty()) {
            return totals;
        }
        for (OrderItem i : items.findByOrder_IdIn(orderIds)) {
            totals.merge(i.getOrder().getId(), lineTotal(i), BigDecimal::add);
        }
        return totals;
    }

    private OrderDto detail(Order o) {
        List<OrderItem> lines = items.findByOrder_Id(o.getId());
        List<OrderItemDto> dtos = lines.stream().map(OrderService::toDto).toList();
        return toDto(o, sum(lines), dtos);
    }

    private static BigDecimal sum(List<OrderItem> lines) {
        return lines.stream().map(OrderService::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal lineTotal(OrderItem i) {
        return Money.lineTotal(i.getQuantity(), i.getPrice(), i.getDiscountPct());
    }

    private static OrderDto toDto(Order o, BigDecimal total, List<OrderItemDto> lines) {
        return new OrderDto(o.getId(), o.getClient().getId(), o.getClient().getName(), o.getOrderDate(),
                o.getDeliveryCost(), o.getStatus().name(), total, lines, o.getExternalId());
    }

    private static OrderItemDto toDto(OrderItem i) {
        return new OrderItemDto(i.getId(), i.getProduct().getId(), i.getProduct().getSku(),
                i.getProduct().getName(), i.getQuantity(), i.getPrice(), i.getDiscountPct(),
                i.getUnitCost(), lineTotal(i));
    }
}
