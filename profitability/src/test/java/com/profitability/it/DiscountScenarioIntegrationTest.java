package com.profitability.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Сценарий согласования скидок: менеджер симулирует и подаёт заявку, аналитик и администратор принимают решение
 * с контролем маржи (порог 10 %; при отрицательной марже одобрить может только администратор).
 */
@DisplayName("Сценарий: симуляция скидки → заявка → согласование с контролем маржи")
class DiscountScenarioIntegrationTest extends IntegrationTestBase {

    private long client;
    private long product;

    private void prepare() throws Exception {
        product = createProduct(admin(), "60.00");
        client = createClient(admin(), salesId(), 10);
    }

    private static String form(long clientId, long productId, String discount, String basePrice) {
        return "{\"clientId\":%d,\"productId\":%d,\"discountPct\":%s,\"basePrice\":%s}"
                .formatted(clientId, productId, discount, basePrice);
    }

    @Test
    @DisplayName("симуляция: маржа, рекомендация, максимальная скидка и кривая; заявка не создаётся")
    void simulate() throws Exception {
        prepare();

        httpPost(sales(), "/api/discounts/simulate", form(client, product, "10", "100.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceAfterDiscount").value(90.00))
                .andExpect(jsonPath("$.marginPct").value(33.33))
                .andExpect(jsonPath("$.thresholdPct").value(10))
                .andExpect(jsonPath("$.recommendation").value("APPROVE"))
                .andExpect(jsonPath("$.maxDiscountPct").value(33.33))
                .andExpect(jsonPath("$.curve.length()").value(11));

        httpPost(sales(), "/api/discounts/simulate", form(client, product, "50", "100.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.marginPct").value(-20.00))
                .andExpect(jsonPath("$.recommendation").value("REJECT"));

        httpGet(admin(), "/api/discounts?clientId=" + client).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("без базовой цены и без истории продаж симуляция невозможна — 409; с историей цена берётся из неё")
    void simulateUsesSalesHistory() throws Exception {
        prepare();
        httpPost(sales(), "/api/discounts/simulate", "{\"clientId\":%d,\"productId\":%d,\"discountPct\":5}".formatted(client, product))
                .andExpect(status().isConflict());

        long order = createOrder(admin(), client, "2020-02-10", "0.00", item(product, "1", "120.00", null));
        ship(admin(), order);

        httpPost(sales(), "/api/discounts/simulate", "{\"clientId\":%d,\"productId\":%d,\"discountPct\":0}".formatted(client, product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basePrice").value(120.00))
                .andExpect(jsonPath("$.marginPct").value(50.00));
    }

    @Test
    @DisplayName("менеджер не может симулировать скидку для чужого клиента")
    void simulateForeignClient() throws Exception {
        prepare();
        String login2 = "sales5-" + unique();
        long sales2 = idOf(body(httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"Other\",\"role\":\"SALES\"}".formatted(login2))
                .andExpect(status().is2xxSuccessful())));
        long foreign = createClient(admin(), sales2, 10);

        httpPost(sales(), "/api/discounts/simulate", form(foreign, product, "5", "100.00"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("заявка с отрицательной маржой: аналитик не может одобрить, администратор — только с обоснованием")
    void negativeMarginApprovalRules() throws Exception {
        prepare();
        long id = idOf(body(httpPost(sales(), "/api/discounts", form(client, product, "50", "100.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.projectedMarginPct").value(-20.00))
                .andExpect(jsonPath("$.recommendation").value("REJECT"))));

        // повторная заявка по той же паре до решения
        httpPost(sales(), "/api/discounts", form(client, product, "40", "100.00")).andExpect(status().isConflict());

        // без обоснования при марже ниже порога — 400
        httpPost(analyst(), "/api/discounts/" + id + "/approve", null).andExpect(status().isBadRequest());
        httpPost(analyst(), "/api/discounts/" + id + "/approve", "{\"comment\":\"  \"}").andExpect(status().isBadRequest());
        // с обоснованием, но отрицательная маржа — только администратор
        httpPost(analyst(), "/api/discounts/" + id + "/approve", "{\"comment\":\"Key client\"}")
                .andExpect(status().isForbidden());
        // администратор одобряет с обоснованием
        httpPost(admin(), "/api/discounts/" + id + "/approve", "{\"comment\":\"Strategic client\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decidedByName").isNotEmpty())
                .andExpect(jsonPath("$.comment").value("Strategic client"));

        // решение окончательное
        httpPost(admin(), "/api/discounts/" + id + "/approve", "{\"comment\":\"again\"}").andExpect(status().isConflict());
        httpPost(analyst(), "/api/discounts/" + id + "/reject", "{\"comment\":\"late\"}").andExpect(status().isConflict());
    }

    @Test
    @DisplayName("отклонение требует причины; аналитик отклоняет заявку с низкой маржой")
    void rejectRules() throws Exception {
        long cheap = createProduct(admin(), "90.00");
        client = createClient(admin(), salesId(), 10);
        long id = idOf(body(httpPost(sales(), "/api/discounts", form(client, cheap, "5", "100.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectedMarginPct").value(5.26))));

        httpPost(analyst(), "/api/discounts/" + id + "/reject", null).andExpect(status().isBadRequest());
        httpPost(analyst(), "/api/discounts/" + id + "/reject", "{\"comment\":\"Margin below threshold\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    @DisplayName("аналитик не подаёт заявки; решения принимают только аналитик и администратор")
    void roleRestrictions() throws Exception {
        prepare();
        httpPost(analyst(), "/api/discounts", form(client, product, "10", "100.00")).andExpect(status().isForbidden());

        long id = idOf(body(httpPost(sales(), "/api/discounts", form(client, product, "10", "100.00"))
                .andExpect(status().isCreated())));
        httpPost(sales(), "/api/discounts/" + id + "/approve", "{\"comment\":\"x\"}").andExpect(status().isForbidden());
        httpPost(analyst(), "/api/discounts/" + id + "/approve", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")); // маржа 33,33 % — обоснование не нужно
    }

    @Test
    @DisplayName("список заявок: фильтры по статусу и клиенту, статистика за период")
    void listAndReport() throws Exception {
        prepare();
        long approvedId = idOf(body(httpPost(sales(), "/api/discounts", form(client, product, "10", "100.00"))
                .andExpect(status().isCreated())));
        httpPost(analyst(), "/api/discounts/" + approvedId + "/approve", null).andExpect(status().isOk());
        long cheap = createProduct(admin(), "90.00");
        long rejectedId = idOf(body(httpPost(sales(), "/api/discounts", form(client, cheap, "5", "100.00"))
                .andExpect(status().isCreated())));
        httpPost(analyst(), "/api/discounts/" + rejectedId + "/reject", "{\"comment\":\"low margin\"}").andExpect(status().isOk());

        httpGet(sales(), "/api/discounts?clientId=" + client).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        httpGet(sales(), "/api/discounts?clientId=" + client + "&status=REJECTED").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(rejectedId));
        httpGet(sales(), "/api/discounts?status=BOGUS").andExpect(status().isBadRequest());

        String month = YearMonth.now().toString();
        httpGet(analyst(), "/api/reports/discounts?from=" + month + "&to=" + month)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total", greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.approved", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.rejected", greaterThanOrEqualTo(1)));
        assertThat(month).matches("\\d{4}-\\d{2}");
    }

    @Test
    @DisplayName("некорректные данные формы: скидка вне 0..100, неизвестные клиент и товар")
    void formValidation() throws Exception {
        prepare();
        httpPost(sales(), "/api/discounts/simulate", form(client, product, "150", "100.00"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.discountPct").exists());
        httpPost(sales(), "/api/discounts/simulate", form(client, 999999999L, "10", "100.00"))
                .andExpect(status().isNotFound());
        httpPost(sales(), "/api/discounts/simulate", form(999999999L, product, "10", "100.00"))
                .andExpect(status().isNotFound());
        httpGet(sales(), "/api/discounts/999999999").andExpect(status().isNotFound());
    }
}
