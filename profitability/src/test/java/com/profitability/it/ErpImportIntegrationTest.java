package com.profitability.it;

import com.profitability.exception.ExternalServiceException;
import com.profitability.integration.ErpClient;
import com.profitability.integration.ErpPayment;
import com.profitability.integration.ErpShipment;
import com.profitability.integration.ErpShipmentLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Интеграция с внешней ERP: HTTP-клиент ErpClient подменяется заглушкой, всё остальное (ImportService,
 * проверки, транзакции, БД, перераспределение затрат) работает по-настоящему.
 * Реальное взаимодействие двух запущенных приложений проверяется вручную (см. docs/TESTING.md, раздел «Ручные проверки»).
 */
@DisplayName("Сценарий интеграции: импорт отгрузок и оплат из ERP")
class ErpImportIntegrationTest extends IntegrationTestBase {

    private static final LocalDate DAY = LocalDate.of(2020, 3, 3);
    private static final String RANGE = "{\"from\":\"2020-03-01\",\"to\":\"2020-03-08\"}";

    @MockitoBean
    private ErpClient erp;

    private static ErpShipment shipment(String id, String unp, String sku) {
        return new ErpShipment(id, unp, DAY, new BigDecimal("3.00"),
                List.of(new ErpShipmentLine(sku, new BigDecimal("2"), new BigDecimal("50.00"), BigDecimal.ZERO)));
    }

    @Test
    @DisplayName("импорт создаёт заказы и платежи, регистрирует оплаты, пропускает некорректные записи и идемпотентен")
    void importCycle() throws Exception {
        String admin = admin();
        String u = unique();
        String sku = "ERP-SKU-" + u;
        String unp = randomUnp();
        createProduct(admin, sku, "40.00");
        long client = createClient(admin, salesId(), 10, unp);
        long pool = idOf(body(httpPost(admin, "/api/cost-pools",
                "{\"name\":\"Rent-" + u + "\",\"period\":\"2020-03-01\",\"amount\":100.00,\"driverType\":\"REVENUE\"}")
                .andExpect(status().isCreated())));

        ErpShipment good = shipment("ERP-T-" + u, unp, sku);
        ErpShipment bad = shipment("ERP-B-" + u, "999999999", sku); // неизвестный УНП
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(good, bad));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(
                new ErpPayment(good.externalId(), new BigDecimal("100.00"), DAY),
                new ErpPayment(bad.externalId(), new BigDecimal("10.00"), DAY)));

        // --- первый импорт
        httpPost(admin, "/api/import/erp", RANGE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shipmentsReceived").value(2))
                .andExpect(jsonPath("$.ordersCreated").value(1))
                .andExpect(jsonPath("$.ordersAlreadyImported").value(0))
                .andExpect(jsonPath("$.paymentsReceived").value(2))
                .andExpect(jsonPath("$.paymentsRegistered").value(1))
                .andExpect(jsonPath("$.reallocatedPools").value(1))
                .andExpect(jsonPath("$.affectedMonths[0]").value("2020-03"))
                .andExpect(jsonPath("$.skipped.length()").value(2))
                .andExpect(jsonPath("$.skipped[?(@.kind=='SHIPMENT')].externalId").value(bad.externalId()))
                .andExpect(jsonPath("$.skipped[?(@.kind=='PAYMENT')].externalId").value(bad.externalId()));

        // заказ: внешний номер, статус PAID после регистрации оплаты, сумма без доставки
        String orders = body(httpGet(admin, "/api/orders?clientId=" + client).andExpect(status().isOk()));
        assertThat(list(orders, "$.content")).hasSize(1);
        assertThat(str(orders, "$.content[0].externalId")).isEqualTo(good.externalId());
        assertThat(str(orders, "$.content[0].status")).isEqualTo("PAID");
        assertThat(dec(orders, "$.content[0].total")).isEqualByComparingTo("100.00");
        assertThat(dec(orders, "$.content[0].deliveryCost")).isEqualByComparingTo("3.00");

        // платёж: срок = дата отгрузки + отсрочка клиента, оплата проставлена датой из ERP
        String payments = body(httpGet(admin, "/api/payments?clientId=" + client).andExpect(status().isOk()));
        assertThat(str(payments, "$.content[0].dueDate")).isEqualTo("2020-03-13");
        assertThat(str(payments, "$.content[0].paidDate")).isEqualTo("2020-03-03");
        assertThat(str(payments, "$.content[0].status")).isEqualTo("PAID");

        // затраты марта перераспределены: единственный клиент получил весь пул
        String allocations = body(httpGet(admin, "/api/cost-pools/" + pool + "/allocations").andExpect(status().isOk()));
        assertThat(list(allocations, "$")).hasSize(1);
        assertThat(dec(allocations, "$[0].allocatedAmount")).isEqualByComparingTo("100.00");

        // себестоимость взята из справочника товаров: маржа = 100 − 80 − 3
        String profit = body(httpGet(admin, "/api/profitability/clients/" + client + "?from=2020-03&to=2020-03&rate=0")
                .andExpect(status().isOk()));
        assertThat(dec(profit, "$.total.grossMargin")).isEqualByComparingTo("17.00");

        // --- повторный импорт ничего не дублирует
        httpPost(admin, "/api/import/erp", RANGE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ordersCreated").value(0))
                .andExpect(jsonPath("$.ordersAlreadyImported").value(1))
                .andExpect(jsonPath("$.paymentsRegistered").value(0))
                .andExpect(jsonPath("$.paymentsAlreadyRegistered").value(1))
                .andExpect(jsonPath("$.skipped.length()").value(2));
        String again = body(httpGet(admin, "/api/orders?clientId=" + client).andExpect(status().isOk()));
        assertThat(list(again, "$.content")).hasSize(1);
    }

    @Test
    @DisplayName("оплата с суммой, не совпадающей с заказом, не регистрируется")
    void paymentAmountMismatch() throws Exception {
        String admin = admin();
        String u = unique();
        String sku = "ERP-SKU-" + u;
        String unp = randomUnp();
        createProduct(admin, sku, "40.00");
        createClient(admin, salesId(), 10, unp);
        ErpShipment s = shipment("ERP-M-" + u, unp, sku);
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(s));
        when(erp.payments(any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(new ErpPayment(s.externalId(), new BigDecimal("99.99"), DAY)));

        httpPost(admin, "/api/import/erp", RANGE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ordersCreated").value(1))
                .andExpect(jsonPath("$.paymentsRegistered").value(0))
                .andExpect(jsonPath("$.skipped.length()").value(1))
                .andExpect(jsonPath("$.skipped[0].kind").value("PAYMENT"));
    }

    @Test
    @DisplayName("ERP недоступна — 502, данные в БД не изменяются")
    void erpUnavailable() throws Exception {
        String admin = admin();
        long client = createClient(admin, salesId(), 10);
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class)))
                .thenThrow(new ExternalServiceException("ERP-система недоступна", new RuntimeException("refused")));

        httpPost(admin, "/api/import/erp", RANGE)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.message").isNotEmpty());

        httpGet(admin, "/api/orders?clientId=" + client).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("некорректный период импорта отвергается до обращения к ERP")
    void invalidRange() throws Exception {
        httpPost(admin(), "/api/import/erp", "{\"from\":\"2020-03-08\",\"to\":\"2020-03-01\"}")
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/import/erp", "{\"from\":\"2020-01-01\",\"to\":\"2020-06-01\"}")
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/import/erp", "{\"from\":\"2020-03-01\"}")
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/import/erp", "{\"from\":\"not-a-date\",\"to\":\"2020-03-01\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("состояние ERP: доступна / недоступна (ответ всегда 200)")
    void erpStatus() throws Exception {
        when(erp.baseUrl()).thenReturn("http://erp.test");
        when(erp.ping()).thenReturn(null);
        httpGet(analyst(), "/api/import/erp/status").andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.url").value("http://erp.test"));

        when(erp.ping()).thenReturn("ERP-система недоступна");
        httpGet(analyst(), "/api/import/erp/status").andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.message").value("ERP-система недоступна"));
    }

    @Test
    @DisplayName("импорт доступен аналитику, но не менеджеру по продажам")
    void roles() throws Exception {
        when(erp.shipments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(erp.payments(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());

        httpPost(analyst(), "/api/import/erp", RANGE).andExpect(status().isOk())
                .andExpect(jsonPath("$.shipmentsReceived").value(0));
        httpPost(sales(), "/api/import/erp", RANGE).andExpect(status().isForbidden());
    }
}
