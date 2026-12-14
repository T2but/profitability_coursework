package com.profitability.service;

import com.profitability.domain.Client;
import com.profitability.domain.CostPool;
import com.profitability.domain.Order;
import com.profitability.domain.Payment;
import com.profitability.domain.Product;
import com.profitability.exception.ExternalServiceException;
import com.profitability.integration.ErpClient;
import com.profitability.integration.ErpPayment;
import com.profitability.integration.ErpShipment;
import com.profitability.integration.ErpShipmentLine;
import com.profitability.repository.ClientRepository;
import com.profitability.repository.CostPoolRepository;
import com.profitability.repository.OrderItemRepository;
import com.profitability.repository.OrderRepository;
import com.profitability.repository.PaymentRepository;
import com.profitability.repository.ProductRepository;
import com.profitability.web.dto.ImportResultDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ImportService: импорт отгрузок и оплат из ERP (модульные проверки логики)")
class ImportServiceTest {

    private static final LocalDate FROM = LocalDate.of(2020, 3, 1);
    private static final LocalDate TO = LocalDate.of(2020, 3, 8);
    private static final LocalDate DAY = LocalDate.of(2020, 3, 3);

    @Mock ErpClient erp;
    @Mock OrderRepository orders;
    @Mock OrderItemRepository items;
    @Mock PaymentRepository payments;
    @Mock ClientRepository clients;
    @Mock ProductRepository products;
    @Mock CostPoolRepository pools;
    @Mock CostService costService;
    @Mock PaymentService paymentService;
    @InjectMocks ImportService service;

    private static ErpShipment shipment(String id, String unp, String sku) {
        return new ErpShipment(id, unp, DAY, new BigDecimal("3.00"),
                List.of(new ErpShipmentLine(sku, new BigDecimal("2"), new BigDecimal("50.00"), BigDecimal.ZERO)));
    }

    private static Client activeClient(int termsDays) {
        Client c = new Client();
        c.setId(1L);
        c.setName("Alpha");
        c.setPaymentTermsDays((short) termsDays);
        return c;
    }

    private static Product product(String sku, String cost) {
        Product p = new Product();
        p.setId(9L);
        p.setSku(sku);
        p.setUnitCost(new BigDecimal(cost));
        return p;
    }

    // ---------------------------------------------------------------- проверка периода и сбои ERP

    @Test
    @DisplayName("начало периода позже конца — ошибка, ERP не вызывается")
    void reversedRange() {
        assertThatThrownBy(() -> service.importFromErp(TO, FROM)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(erp);
    }

    @Test
    @DisplayName("период длиннее 93 дней — ошибка, ERP не вызывается")
    void tooLongRange() {
        assertThatThrownBy(() -> service.importFromErp(FROM, FROM.plusDays(94)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(erp);
        // граница допустима
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        assertThat(service.importFromErp(FROM, FROM.plusDays(93)).ordersCreated()).isZero();
    }

    @Test
    @DisplayName("ERP недоступна — исключение до любых изменений в БД")
    void erpUnavailable() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenThrow(new ExternalServiceException("ERP down", new RuntimeException()));

        assertThatThrownBy(() -> service.importFromErp(FROM, TO)).isInstanceOf(ExternalServiceException.class);
        verifyNoInteractions(orders, items, payments, costService, paymentService);
    }

    // ---------------------------------------------------------------- отгрузки

    @Test
    @DisplayName("отгрузка с неизвестным УНП пропускается с причиной")
    void unknownClientSkipped() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(shipment("ERP-1", "999999999", "SKU-1")));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(products.findBySkuIn(any())).thenReturn(List.of(product("SKU-1", "40.00")));
        when(clients.findByUnp("999999999")).thenReturn(Optional.empty());

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.shipmentsReceived()).isEqualTo(1);
        assertThat(r.ordersCreated()).isZero();
        assertThat(r.skipped()).hasSize(1);
        assertThat(r.skipped().get(0).kind()).isEqualTo("SHIPMENT");
        assertThat(r.skipped().get(0).externalId()).isEqualTo("ERP-1");
        assertThat(r.skipped().get(0).reason()).contains("999999999");
        verify(orders, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("отгрузка с неизвестным артикулом пропускается")
    void unknownSkuSkipped() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(shipment("ERP-2", "190000001", "SKU-9999")));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(products.findBySkuIn(any())).thenReturn(List.of());
        when(clients.findByUnp("190000001")).thenReturn(Optional.of(activeClient(10)));

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.ordersCreated()).isZero();
        assertThat(r.skipped()).hasSize(1);
        assertThat(r.skipped().get(0).reason()).contains("SKU-9999");
    }

    @Test
    @DisplayName("отгрузка без внешнего номера пропускается")
    void missingExternalId() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(shipment(null, "190000001", "SKU-1")));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(products.findBySkuIn(any())).thenReturn(List.of(product("SKU-1", "40.00")));

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.ordersCreated()).isZero();
        assertThat(r.skipped()).hasSize(1);
    }

    @Test
    @DisplayName("уже импортированная отгрузка считается, но не создаётся повторно")
    void alreadyImported() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(shipment("ERP-3", "190000001", "SKU-1")));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(products.findBySkuIn(any())).thenReturn(List.of(product("SKU-1", "40.00")));
        when(orders.existsByExternalId("ERP-3")).thenReturn(true);

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.ordersCreated()).isZero();
        assertThat(r.ordersAlreadyImported()).isEqualTo(1);
        assertThat(r.skipped()).isEmpty();
        verify(orders, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("корректная отгрузка создаёт заказ SHIPPED и платёж со сроком «дата + отсрочка клиента»")
    void validShipmentCreatesOrderAndPayment() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(shipment("ERP-4", "190000001", "SKU-1")));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(products.findBySkuIn(any())).thenReturn(List.of(product("SKU-1", "40.00")));
        when(clients.findByUnp("190000001")).thenReturn(Optional.of(activeClient(10)));
        when(orders.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        CostPool pool = new CostPool();
        pool.setId(7L);
        when(pools.findByPeriod(LocalDate.of(2020, 3, 1))).thenReturn(List.of(pool));

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.ordersCreated()).isEqualTo(1);
        assertThat(r.affectedMonths()).containsExactly("2020-03");
        assertThat(r.reallocatedPools()).isEqualTo(1);
        verify(costService).allocate(7L);

        ArgumentCaptor<Order> order = ArgumentCaptor.forClass(Order.class);
        verify(orders).save(order.capture());
        assertThat(order.getValue().getExternalId()).isEqualTo("ERP-4");
        assertThat(order.getValue().getStatus().name()).isEqualTo("SHIPPED");

        ArgumentCaptor<Payment> payment = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(payment.capture());
        assertThat(payment.getValue().getAmount()).isEqualByComparingTo("100.00"); // 2 × 50, без доставки
        assertThat(payment.getValue().getDueDate()).isEqualTo(DAY.plusDays(10));
        assertThat(payment.getValue().getPaidDate()).isNull();
    }

    // ---------------------------------------------------------------- оплаты

    @Test
    @DisplayName("оплата по неимпортированной отгрузке пропускается")
    void paymentForUnknownOrder() {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(erp.payments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(new ErpPayment("ERP-X", new BigDecimal("10.00"), DAY)));
        when(orders.findByExternalIdIn(any())).thenReturn(List.of());

        ImportResultDto r = service.importFromErp(FROM, TO);

        assertThat(r.paymentsReceived()).isEqualTo(1);
        assertThat(r.paymentsRegistered()).isZero();
        assertThat(r.skipped()).hasSize(1);
        assertThat(r.skipped().get(0).kind()).isEqualTo("PAYMENT");
        verifyNoInteractions(paymentService);
    }
}
