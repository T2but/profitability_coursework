package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.DiscountRequest;
import com.profitability.domain.Product;
import com.profitability.domain.User;
import com.profitability.domain.enums.RequestStatus;
import com.profitability.exception.BusinessRuleException;
import com.profitability.exception.NotFoundException;
import com.profitability.repository.DiscountRequestRepository;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.ProductRepository;
import com.profitability.repository.UserRepository;
import com.profitability.security.AccessGuard;
import com.profitability.security.CurrentUser;
import com.profitability.web.dto.DiscountDto;
import com.profitability.web.dto.DiscountForm;
import com.profitability.web.dto.SimulationDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("DiscountService: маржа, рекомендация, максимальная скидка, правила согласования")
class DiscountServiceTest {

    @Mock DiscountRequestRepository requests;
    @Mock ClientService clientService;
    @Mock ProductRepository products;
    @Mock OrderItemRepository items;
    @Mock UserRepository users;
    @Mock CurrentUser current;
    @Mock AccessGuard guard;
    @InjectMocks DiscountService service;

    private Client client;
    private Product product;
    private User actor;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "minMargin", BigDecimal.TEN);
        User manager = new User();
        manager.setId(1L);
        client = new Client();
        client.setId(1L);
        client.setName("Alpha");
        client.setManager(manager);
        product = new Product();
        product.setId(2L);
        product.setSku("SKU-2");
        product.setName("Widget");
        product.setUnitCost(new BigDecimal("60.00"));
        actor = new User();
        actor.setId(5L);
        actor.setFullName("Decider");
        when(clientService.accessible(1L)).thenReturn(client);
        when(products.findById(2L)).thenReturn(Optional.of(product));
        when(current.id()).thenReturn(5L);
        when(users.getReferenceById(5L)).thenReturn(actor);
        when(requests.save(any(DiscountRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static DiscountForm form(String discount, String basePrice) {
        return new DiscountForm(1L, 2L, new BigDecimal(discount), basePrice == null ? null : new BigDecimal(basePrice));
    }

    private DiscountRequest pending(String projectedMargin) {
        User author = new User();
        author.setId(3L);
        author.setFullName("Seller");
        DiscountRequest r = new DiscountRequest();
        r.setId(77L);
        r.setClient(client);
        r.setProduct(product);
        r.setRequestedDiscountPct(new BigDecimal("10.00"));
        r.setProjectedMarginPct(new BigDecimal(projectedMargin));
        r.setStatus(RequestStatus.PENDING);
        r.setRequestedBy(author);
        when(requests.findById(77L)).thenReturn(Optional.of(r));
        return r;
    }

    // ---------------------------------------------------------------- симуляция

    @Test
    @DisplayName("симуляция: цена со скидкой, прогнозная маржа, порог и рекомендация")
    void simulateApprove() {
        SimulationDto s = service.simulate(form("10", "100.00"));

        assertThat(s.priceAfterDiscount()).isEqualByComparingTo("90.00");
        assertThat(s.marginPct()).isEqualByComparingTo("33.33");   // (90 − 60) / 90
        assertThat(s.thresholdPct()).isEqualByComparingTo("10");
        assertThat(s.recommendation()).isEqualTo("APPROVE");
        assertThat(s.unitCost()).isEqualByComparingTo("60.00");
    }

    @Test
    @DisplayName("максимально допустимая скидка: маржа на ней не ниже порога")
    void maxDiscount() {
        SimulationDto s = service.simulate(form("10", "100.00"));

        assertThat(s.maxDiscountPct()).isEqualByComparingTo("33.33"); // 1 − 60 / (0,9 · 100)
    }

    @Test
    @DisplayName("кривая «скидка — маржа»: 11 точек от 0 до 50 % с шагом 5")
    void curve() {
        List<SimulationDto.Point> curve = service.simulate(form("10", "100.00")).curve();

        assertThat(curve).hasSize(11);
        assertThat(curve.get(0).discountPct()).isEqualByComparingTo("0");
        assertThat(curve.get(0).priceAfterDiscount()).isEqualByComparingTo("100.00");
        assertThat(curve.get(0).marginPct()).isEqualByComparingTo("40.00");
        assertThat(curve.get(10).discountPct()).isEqualByComparingTo("50");
        assertThat(curve.get(10).marginPct()).isEqualByComparingTo("-20.00");
    }

    @Test
    @DisplayName("скидка, при которой цена ниже себестоимости, даёт отрицательную маржу и отказ")
    void negativeMargin() {
        SimulationDto s = service.simulate(form("50", "100.00"));

        assertThat(s.marginPct()).isEqualByComparingTo("-20.00");
        assertThat(s.recommendation()).isEqualTo("REJECT");
    }

    @Test
    @DisplayName("скидка 100 % — маржа −100 %, без деления на ноль")
    void fullDiscount() {
        SimulationDto s = service.simulate(form("100", "100.00"));

        assertThat(s.priceAfterDiscount()).isEqualByComparingTo("0.00");
        assertThat(s.marginPct()).isEqualByComparingTo("-100.00");
    }

    @Test
    @DisplayName("маржа ровно на пороге — рекомендация APPROVE")
    void marginAtThreshold() {
        // цена 100, себестоимость 60 → при цене 66,67 маржа ≈ 10 %; проверяем границу через базовую цену
        product.setUnitCost(new BigDecimal("90.00"));
        SimulationDto s = service.simulate(form("0", "100.00")); // маржа 10,00 %

        assertThat(s.marginPct()).isEqualByComparingTo("10.00");
        assertThat(s.recommendation()).isEqualTo("APPROVE");
    }

    @Test
    @DisplayName("если себестоимость выше цены, максимальная скидка равна нулю")
    void maxDiscountZeroWhenCostTooHigh() {
        product.setUnitCost(new BigDecimal("150.00"));

        assertThat(service.simulate(form("5", "100.00")).maxDiscountPct()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("без базовой цены берётся цена последней продажи клиенту")
    void basePriceFromClientHistory() {
        var item = new com.profitability.domain.OrderItem();
        item.setPrice(new BigDecimal("120.00"));
        when(items.findClientProductHistory(eq(1L), eq(2L), any(Pageable.class))).thenReturn(List.of(item));

        SimulationDto s = service.simulate(form("0", null));

        assertThat(s.basePrice()).isEqualByComparingTo("120.00");
    }

    @Test
    @DisplayName("если у клиента нет продаж, берётся цена последней продажи товара любому клиенту")
    void basePriceFromProductHistory() {
        var item = new com.profitability.domain.OrderItem();
        item.setPrice(new BigDecimal("110.00"));
        when(items.findClientProductHistory(eq(1L), eq(2L), any(Pageable.class))).thenReturn(List.of());
        when(items.findProductHistory(eq(2L), any(Pageable.class))).thenReturn(List.of(item));

        assertThat(service.simulate(form("0", null)).basePrice()).isEqualByComparingTo("110.00");
    }

    @Test
    @DisplayName("нет истории продаж и не задана цена — бизнес-ошибка")
    void noHistory() {
        when(items.findClientProductHistory(eq(1L), eq(2L), any(Pageable.class))).thenReturn(List.of());
        when(items.findProductHistory(eq(2L), any(Pageable.class))).thenReturn(List.of());

        assertThatThrownBy(() -> service.simulate(form("5", null))).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    @DisplayName("несуществующий товар — NotFoundException")
    void unknownProduct() {
        when(products.findById(2L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.simulate(form("5", "100.00"))).isInstanceOf(NotFoundException.class);
    }

    // ---------------------------------------------------------------- подача заявки

    @Test
    @DisplayName("заявка сохраняется со статусом PENDING и прогнозной маржой")
    void createRequest() {
        when(clientService.accessible(1L)).thenReturn(client);
        when(requests.existsByClient_IdAndProduct_IdAndStatus(1L, 2L, RequestStatus.PENDING)).thenReturn(false);
        User author = new User();
        author.setId(5L);
        author.setFullName("Seller");
        when(users.getReferenceById(5L)).thenReturn(author);

        DiscountDto dto = service.create(form("10", "100.00"));

        assertThat(dto.status()).isEqualTo("PENDING");
        assertThat(dto.projectedMarginPct()).isEqualByComparingTo("33.33");
        assertThat(dto.recommendation()).isEqualTo("APPROVE");
    }

    @Test
    @DisplayName("повторная заявка по той же паре клиент+товар до решения отвергается")
    void duplicatePending() {
        when(requests.existsByClient_IdAndProduct_IdAndStatus(1L, 2L, RequestStatus.PENDING)).thenReturn(true);

        assertThatThrownBy(() -> service.create(form("10", "100.00"))).isInstanceOf(BusinessRuleException.class);
        verify(requests, never()).save(any(DiscountRequest.class));
    }

    @Test
    @DisplayName("заявка для отключённого клиента невозможна")
    void inactiveClient() {
        client.setActive(false);

        assertThatThrownBy(() -> service.create(form("10", "100.00"))).isInstanceOf(BusinessRuleException.class);
    }

    // ---------------------------------------------------------------- согласование

    @Test
    @DisplayName("одобрение при марже выше порога возможно без комментария")
    void approveHighMargin() {
        pending("33.33");
        when(current.hasRole("ADMIN")).thenReturn(false);

        DiscountDto dto = service.approve(77L, null);

        assertThat(dto.status()).isEqualTo("APPROVED");
        assertThat(dto.decidedByName()).isEqualTo("Decider");
        assertThat(dto.decidedAt()).isNotNull();
    }

    @Test
    @DisplayName("одобрение при марже ниже порога требует обоснования")
    void approveLowMarginNeedsComment() {
        pending("5.26");

        assertThatThrownBy(() -> service.approve(77L, "  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.approve(77L, null)).isInstanceOf(IllegalArgumentException.class);
        verify(requests, never()).save(any(DiscountRequest.class));
    }

    @Test
    @DisplayName("одобрение при марже ниже порога с комментарием проходит, комментарий обрезается по краям")
    void approveLowMarginWithComment() {
        pending("5.26");

        DiscountDto dto = service.approve(77L, "  Key client  ");

        assertThat(dto.status()).isEqualTo("APPROVED");
        assertThat(dto.comment()).isEqualTo("Key client");
    }

    @Test
    @DisplayName("отрицательную маржу может одобрить только администратор")
    void negativeMarginAdminOnly() {
        pending("-20.00");
        when(current.hasRole("ADMIN")).thenReturn(false);

        assertThatThrownBy(() -> service.approve(77L, "reason")).isInstanceOf(AccessDeniedException.class);

        when(current.hasRole("ADMIN")).thenReturn(true);
        assertThat(service.approve(77L, "reason").status()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("отклонение требует причины")
    void rejectNeedsReason() {
        pending("5.26");

        assertThatThrownBy(() -> service.reject(77L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.reject(77L, "Too low").status()).isEqualTo("REJECTED");
    }

    @Test
    @DisplayName("решение по уже рассмотренной заявке невозможно")
    void alreadyDecided() {
        DiscountRequest r = pending("33.33");
        r.setStatus(RequestStatus.APPROVED);

        assertThatThrownBy(() -> service.approve(77L, "x")).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.reject(77L, "x")).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    @DisplayName("несуществующая заявка — NotFoundException")
    void unknownRequest() {
        when(requests.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.approve(999L, "x")).isInstanceOf(NotFoundException.class);
    }
}
