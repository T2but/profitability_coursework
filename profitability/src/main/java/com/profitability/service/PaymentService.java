package com.profitability.service;

import com.profitability.domain.Order;
import com.profitability.domain.Payment;
import com.profitability.domain.enums.OrderStatus;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.security.AccessGuard;
import com.profitability.util.Paging;
import com.profitability.web.dto.PageResponse;
import com.profitability.web.dto.PaymentDto;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PaymentService {

    public static final String PAID = "PAID";
    public static final String UNPAID = "UNPAID";
    public static final String OVERDUE = "OVERDUE";

    private static final Map<String, String> SORT = Map.of(
            "id", "id", "dueDate", "dueDate", "paidDate", "paidDate", "amount", "amount");

    private final PaymentRepository payments;
    private final OrderRepository orders;
    private final AccessGuard guard;

    /** Фильтры: заказ, клиент, статус (PAID / UNPAID / OVERDUE); SALES видит платежи только своих клиентов. */
    @Transactional(readOnly = true)
    public PageResponse<PaymentDto> search(Long orderId, Long clientId, String status,
                                           Integer page, Integer size, String sort) {
        if (status != null && !status.isBlank() && !List.of(PAID, UNPAID, OVERDUE).contains(status)) {
            throw new IllegalArgumentException("Недопустимый статус платежа: " + status);
        }
        LocalDate today = LocalDate.now();
        Long manager = guard.managerFilter();
        String st = (status == null || status.isBlank()) ? null : status;
        Specification<Payment> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (orderId != null) {
                p.add(cb.equal(root.get("order").get("id"), orderId));
            }
            if (clientId != null) {
                p.add(cb.equal(root.get("order").get("client").get("id"), clientId));
            }
            if (manager != null) {
                p.add(cb.equal(root.get("order").get("client").get("manager").get("id"), manager));
            }
            if (PAID.equals(st)) {
                p.add(cb.isNotNull(root.get("paidDate")));
            } else if (OVERDUE.equals(st)) {
                p.add(cb.isNull(root.get("paidDate")));
                p.add(cb.lessThan(root.<LocalDate>get("dueDate"), today));
            } else if (UNPAID.equals(st)) {
                p.add(cb.isNull(root.get("paidDate")));
                p.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("dueDate"), today));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Payment> result = payments.findAll(spec, Paging.request(page, size, sort, SORT, "dueDate,asc"));
        return PageResponse.of(result, p -> toDto(p, today));
    }

    /**
     * Регистрация поступления платежа. Если по заказу не осталось неоплаченных платежей,
     * заказ переводится в статус PAID (оба изменения в одной транзакции).
     */
    @Transactional
    public PaymentDto pay(Long id, LocalDate paidDate) {
        Payment p = payments.findById(id).orElseThrow(() -> new NotFoundException("Платёж не найден: " + id));
        if (p.getPaidDate() != null) {
            throw new BusinessRuleException("Платёж уже зарегистрирован как оплаченный");
        }
        Order o = p.getOrder();
        if (o.getStatus() != OrderStatus.SHIPPED) {
            throw new BusinessRuleException("Платёж можно принять только по отгруженному заказу (сейчас "
                    + o.getStatus() + ")");
        }
        LocalDate today = LocalDate.now();
        LocalDate date = paidDate == null ? today : paidDate;
        if (date.isAfter(today)) {
            throw new IllegalArgumentException("Дата оплаты не может быть в будущем");
        }
        if (date.isBefore(o.getOrderDate())) {
            throw new IllegalArgumentException("Дата оплаты не может быть раньше даты заказа");
        }
        p.setPaidDate(date);
        payments.save(p);
        boolean allPaid = payments.findByOrder_Id(o.getId()).stream().allMatch(x -> x.getPaidDate() != null);
        if (allPaid) {
            o.setStatus(OrderStatus.PAID);
            orders.save(o);
        }
        return toDto(p, today);
    }

    static PaymentDto toDto(Payment p, LocalDate today) {
        Order o = p.getOrder();
        String status;
        long days;
        if (p.getPaidDate() != null) {
            status = PAID;
            days = Math.max(0, ChronoUnit.DAYS.between(p.getDueDate(), p.getPaidDate()));
        } else if (p.getDueDate().isBefore(today)) {
            status = OVERDUE;
            days = ChronoUnit.DAYS.between(p.getDueDate(), today);
        } else {
            status = UNPAID;
            days = 0;
        }
        return new PaymentDto(p.getId(), o.getId(), o.getClient().getId(), o.getClient().getName(),
                p.getAmount(), p.getDueDate(), p.getPaidDate(), status, days);
    }
}
