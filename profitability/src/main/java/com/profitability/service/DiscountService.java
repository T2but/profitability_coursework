package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.DiscountRequest;
import com.profitability.domain.OrderItem;
import com.profitability.domain.Product;
import com.profitability.domain.enums.RequestStatus;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.DiscountRequestRepository;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.ProductRepository;
import com.profitability.repository.UserRepository;
import com.profitability.security.AccessGuard;
import com.profitability.security.CurrentUser;
import com.profitability.util.Money;
import com.profitability.util.Paging;
import com.profitability.web.dto.DiscountDto;
import com.profitability.web.dto.DiscountForm;
import com.profitability.web.dto.PageResponse;
import com.profitability.web.dto.SimulationDto;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Заявки на скидку и контроль маржи (блок-схема 2, процесс согласования BPMN).
 * Прогнозная маржа = (цена со скидкой − себестоимость) / цена со скидкой × 100 %.
 * Рекомендация: одобрить, если маржа не ниже порога app.finance.min-margin-pct.
 */
@Service
@RequiredArgsConstructor
public class DiscountService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Map<String, String> SORT = Map.of(
            "id", "id", "createdAt", "createdAt", "status", "status",
            "discount", "requestedDiscountPct", "margin", "projectedMarginPct");

    private final DiscountRequestRepository requests;
    private final ClientService clientService;
    private final ProductRepository products;
    private final OrderItemRepository items;
    private final UserRepository users;
    private final CurrentUser current;
    private final AccessGuard guard;

    /** Минимально допустимая маржа, %. */
    @Value("${app.finance.min-margin-pct:10}")
    private BigDecimal minMargin;

    // ------------------------------------------------------------------ расчёт

    private record Calc(BigDecimal basePrice, BigDecimal unitCost, BigDecimal priceAfter, BigDecimal marginPct) {
    }

    private Calc calc(BigDecimal basePrice, BigDecimal unitCost, BigDecimal discountPct) {
        BigDecimal priceAfter = Money.lineTotal(BigDecimal.ONE, basePrice, discountPct);
        BigDecimal margin = priceAfter.signum() > 0
                ? priceAfter.subtract(unitCost).multiply(HUNDRED).divide(priceAfter, 2, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(-100).setScale(2);
        return new Calc(basePrice, unitCost, priceAfter, margin);
    }

    /** Наибольшая скидка (с округлением вниз до 0,01 %), при которой маржа остаётся не ниже порога. */
    private BigDecimal maxDiscount(BigDecimal basePrice, BigDecimal unitCost) {
        BigDecimal t = minMargin.divide(HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal denominator = BigDecimal.ONE.subtract(t).multiply(basePrice);
        if (basePrice.signum() <= 0 || denominator.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal d = BigDecimal.ONE.subtract(unitCost.divide(denominator, 8, RoundingMode.HALF_UP)).multiply(HUNDRED);
        if (d.signum() < 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return d.min(HUNDRED).setScale(2, RoundingMode.DOWN);
    }

    private BigDecimal resolveBasePrice(Long clientId, Long productId, BigDecimal override) {
        if (override != null) {
            return override;
        }
        List<OrderItem> own = items.findClientProductHistory(clientId, productId, PageRequest.of(0, 1));
        if (!own.isEmpty()) {
            return own.get(0).getPrice();
        }
        List<OrderItem> any = items.findProductHistory(productId, PageRequest.of(0, 1));
        if (!any.isEmpty()) {
            return any.get(0).getPrice();
        }
        throw new BusinessRuleException("Нет истории продаж этого товара: укажите базовую цену (basePrice)");
    }

    private String recommendation(BigDecimal margin) {
        return margin.compareTo(minMargin) >= 0 ? "APPROVE" : "REJECT";
    }

    // ------------------------------------------------------------------ операции

    /** Симуляция скидки без сохранения (what-if): расчёт, порог, максимальная скидка и кривая 0..50 %. */
    @Transactional(readOnly = true)
    public SimulationDto simulate(DiscountForm f) {
        Client client = clientService.accessible(f.clientId());
        Product product = findProduct(f.productId());
        BigDecimal base = resolveBasePrice(client.getId(), product.getId(), f.basePrice());
        Calc c = calc(base, product.getUnitCost(), f.discountPct());
        List<SimulationDto.Point> curve = new ArrayList<>();
        for (int d = 0; d <= 50; d += 5) {
            Calc p = calc(base, product.getUnitCost(), BigDecimal.valueOf(d).setScale(2));
            curve.add(new SimulationDto.Point(BigDecimal.valueOf(d).setScale(2), p.priceAfter(), p.marginPct()));
        }
        return new SimulationDto(client.getId(), product.getId(), product.getName(), base, product.getUnitCost(),
                f.discountPct(), c.priceAfter(), c.marginPct(), minMargin, recommendation(c.marginPct()),
                maxDiscount(base, product.getUnitCost()), curve);
    }

    @Transactional
    public DiscountDto create(DiscountForm f) {
        Client client = clientService.accessible(f.clientId());
        if (!client.isActive()) {
            throw new BusinessRuleException("Клиент отключён, заявка невозможна");
        }
        Product product = findProduct(f.productId());
        if (requests.existsByClient_IdAndProduct_IdAndStatus(client.getId(), product.getId(), RequestStatus.PENDING)) {
            throw new BusinessRuleException("Заявка на этот товар для клиента уже ожидает решения");
        }
        Calc c = calc(resolveBasePrice(client.getId(), product.getId(), f.basePrice()),
                product.getUnitCost(), f.discountPct());
        DiscountRequest r = new DiscountRequest();
        r.setClient(client);
        r.setProduct(product);
        r.setRequestedDiscountPct(f.discountPct());
        r.setProjectedMarginPct(c.marginPct());
        r.setStatus(RequestStatus.PENDING);
        r.setRequestedBy(users.getReferenceById(current.id()));
        return toDto(requests.save(r));
    }

    @Transactional(readOnly = true)
    public PageResponse<DiscountDto> search(RequestStatus status, Long clientId, Integer page, Integer size, String sort) {
        Long manager = guard.managerFilter();
        Specification<DiscountRequest> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (clientId != null) {
                p.add(cb.equal(root.get("client").get("id"), clientId));
            }
            if (manager != null) {
                p.add(cb.equal(root.get("client").get("manager").get("id"), manager));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<DiscountRequest> result = requests.findAll(spec, Paging.request(page, size, sort, SORT, "createdAt,desc"));
        return PageResponse.of(result, this::toDto);
    }

    @Transactional(readOnly = true)
    public DiscountDto get(Long id) {
        DiscountRequest r = find(id);
        guard.checkClient(r.getClient());
        return toDto(r);
    }

    /**
     * Одобрение. Контроль маржи: если маржа ниже порога - обязателен комментарий-обоснование,
     * если маржа отрицательная - одобрить может только администратор.
     */
    @Transactional
    public DiscountDto approve(Long id, String comment) {
        DiscountRequest r = pending(id);
        if (r.getProjectedMarginPct().compareTo(minMargin) < 0 && isBlank(comment)) {
            throw new IllegalArgumentException("Маржа ниже порога " + minMargin + " %: укажите обоснование решения");
        }
        if (r.getProjectedMarginPct().signum() < 0 && !current.hasRole("ADMIN")) {
            throw new AccessDeniedException("Скидку с отрицательной маржой может одобрить только администратор");
        }
        return decide(r, RequestStatus.APPROVED, comment);
    }

    @Transactional
    public DiscountDto reject(Long id, String comment) {
        DiscountRequest r = pending(id);
        if (isBlank(comment)) {
            throw new IllegalArgumentException("Укажите причину отклонения");
        }
        return decide(r, RequestStatus.REJECTED, comment);
    }

    private DiscountDto decide(DiscountRequest r, RequestStatus status, String comment) {
        r.setStatus(status);
        r.setDecidedBy(users.getReferenceById(current.id()));
        r.setDecidedAt(Instant.now());
        r.setComment(isBlank(comment) ? null : comment.trim());
        return toDto(requests.save(r));
    }

    private DiscountRequest pending(Long id) {
        DiscountRequest r = find(id);
        if (r.getStatus() != RequestStatus.PENDING) {
            throw new BusinessRuleException("Решение по заявке уже принято (" + r.getStatus() + ")");
        }
        return r;
    }

    private DiscountRequest find(Long id) {
        return requests.findById(id).orElseThrow(() -> new NotFoundException("Заявка не найдена: " + id));
    }

    private Product findProduct(Long id) {
        return products.findById(id).orElseThrow(() -> new NotFoundException("Товар не найден: " + id));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private DiscountDto toDto(DiscountRequest r) {
        return new DiscountDto(r.getId(), r.getClient().getId(), r.getClient().getName(),
                r.getProduct().getId(), r.getProduct().getSku(), r.getProduct().getName(),
                r.getRequestedDiscountPct(), r.getProjectedMarginPct(), minMargin,
                recommendation(r.getProjectedMarginPct()), r.getStatus().name(),
                r.getRequestedBy().getId(), r.getRequestedBy().getFullName(),
                r.getDecidedBy() == null ? null : r.getDecidedBy().getFullName(), r.getComment(),
                r.getCreatedAt(), r.getDecidedAt());
    }
}
