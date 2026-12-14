package com.profitability.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Обработка некорректных входных данных и типовых ошибок (требование 3.6.1): проверка полей, бизнес-правил,
 * автоматов состояний заказа и платежа, параметров запросов. Все ответы об ошибках имеют единый формат ApiError.
 */
@DisplayName("Некорректные данные и ошибки: валидация, бизнес-правила, коды ответов")
class ValidationAndErrorsIntegrationTest extends IntegrationTestBase {

    private static String clientJson(String name, String unp, String segment, Object terms, Long manager) {
        return "{\"name\":%s,\"unp\":\"%s\",\"segment\":\"%s\",\"paymentTermsDays\":%s,\"managerId\":%s}"
                .formatted(name == null ? "null" : "\"" + name + "\"", unp, segment, terms, manager);
    }

    // ------------------------------------------------------------------ клиенты

    @Test
    @DisplayName("клиент: неверный УНП, пустое название, отсрочка вне диапазона — 400 с перечнем полей")
    void clientFieldValidation() throws Exception {
        long sales = salesId();
        httpPost(admin(), "/api/clients", clientJson("Name", "12", "A", 10, sales))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.unp").exists());
        httpPost(admin(), "/api/clients", clientJson(" ", "123456780", "A", 10, sales))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.name").exists());
        httpPost(admin(), "/api/clients", clientJson("Name", "123456780", "A", 400, sales))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.paymentTermsDays").exists());
        httpPost(admin(), "/api/clients", clientJson("Name", "123456780", "A", -1, sales))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/clients", clientJson("Name", "abcdefghi", "A", 10, sales))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("клиент: неизвестный сегмент и повреждённый JSON — 400")
    void clientMalformed() throws Exception {
        long sales = salesId();
        httpPost(admin(), "/api/clients", clientJson("Name", "123456780", "Z", 10, sales)).andExpect(status().isBadRequest());
        httpPost(admin(), "/api/clients", "{not json").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("клиент: администратор обязан указать менеджера; менеджером может быть только SALES")
    void clientManagerRules() throws Exception {
        httpPost(admin(), "/api/clients", clientJson("Name", randomUnp(), "A", 10, null)).andExpect(status().isBadRequest());
        httpPost(admin(), "/api/clients", clientJson("Name", randomUnp(), "A", 10, userId("analyst")))
                .andExpect(status().isConflict());
        httpPost(admin(), "/api/clients", clientJson("Name", randomUnp(), "A", 10, 999999999L))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("клиент: УНП уникален; менеджер по продажам закрепляет клиента за собой")
    void clientUniquenessAndOwnership() throws Exception {
        String unp = randomUnp();
        createClient(admin(), salesId(), 10, unp);
        httpPost(admin(), "/api/clients", clientJson("Another", unp, "A", 10, salesId())).andExpect(status().isConflict());

        // SALES: managerId игнорируется, клиент закрепляется за самим менеджером
        long salesId = salesId();
        httpPost(sales(), "/api/clients", clientJson("Own client", randomUnp(), "C", 5, userId("analyst")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.managerId").value(salesId));
    }

    @Test
    @DisplayName("клиент: поиск и фильтр по сегменту; размер страницы ограничен 200")
    void clientSearchAndPaging() throws Exception {
        String unp = randomUnp();
        createClient(admin(), salesId(), 10, unp);

        httpGet(admin(), "/api/clients?q=" + unp).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        httpGet(admin(), "/api/clients?q=" + unp + "&segment=B").andExpect(jsonPath("$.totalElements").value(1));
        httpGet(admin(), "/api/clients?q=" + unp + "&segment=A").andExpect(jsonPath("$.totalElements").value(0));
        httpGet(admin(), "/api/clients?size=1000").andExpect(status().isOk()).andExpect(jsonPath("$.size").value(200));
        httpGet(admin(), "/api/clients?sort=password,asc").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("клиент: удаление без связанных данных проходит, со связанными заказами — 409")
    void clientDeletion() throws Exception {
        long free = createClient(admin(), salesId(), 10);
        httpDelete(admin(), "/api/clients/" + free).andExpect(status().is2xxSuccessful());
        httpGet(admin(), "/api/clients/" + free).andExpect(status().isNotFound());

        long product = createProduct(admin(), "10.00");
        long busy = createClient(admin(), salesId(), 10);
        createOrder(admin(), busy, "2020-01-10", "0.00", item(product, "1", "20.00", null));
        httpDelete(admin(), "/api/clients/" + busy).andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ товары

    @Test
    @DisplayName("товар: отрицательная себестоимость и пустой артикул — 400; дубликат артикула — 409")
    void productValidation() throws Exception {
        httpPost(admin(), "/api/products", "{\"sku\":\"S-" + unique() + "\",\"name\":\"X\",\"unit\":\"pcs\",\"unitCost\":-1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.unitCost").exists());
        httpPost(admin(), "/api/products", "{\"sku\":\"\",\"name\":\"X\",\"unit\":\"pcs\",\"unitCost\":1}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.sku").exists());
        httpPost(admin(), "/api/products", "{\"sku\":\"S-" + unique() + "\",\"name\":\"X\",\"unit\":\"pcs\",\"unitCost\":1.234}")
                .andExpect(status().isBadRequest()); // больше двух знаков после запятой

        String sku = "DUP-" + unique();
        createProduct(admin(), sku, "5.00");
        httpPost(admin(), "/api/products", "{\"sku\":\"" + sku + "\",\"name\":\"Y\",\"unit\":\"pcs\",\"unitCost\":6.00}")
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("несуществующие записи — 404 в едином формате ошибки")
    void notFound() throws Exception {
        httpGet(admin(), "/api/clients/999999999").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.path").value("/api/clients/999999999"));
        httpGet(admin(), "/api/products/999999999").andExpect(status().isNotFound());
        httpGet(admin(), "/api/orders/999999999").andExpect(status().isNotFound());
        httpPost(admin(), "/api/payments/999999999/pay", null).andExpect(status().isNotFound());
        httpGet(admin(), "/api/cost-pools/999999999/allocations").andExpect(status().isNotFound());
        httpDelete(admin(), "/api/cost-pools/999999999").andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ заказы

    @Test
    @DisplayName("заказ: пустой список строк, нулевое количество, скидка > 100, дубль товара, неизвестные клиент и товар")
    void orderValidation() throws Exception {
        long product = createProduct(admin(), "10.00");
        long client = createClient(admin(), salesId(), 10);

        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "0.00"))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "0.00", item(product, "0", "10.00", null)))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "0.00", item(product, "1", "10.00", "101")))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "-5.00", item(product, "1", "10.00", null)))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/orders",
                orderJson(client, "2020-01-10", "0.00", item(product, "1", "10.00", null), item(product, "2", "10.00", null)))
                .andExpect(status().isBadRequest());
        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "0.00", item(999999999L, "1", "10.00", null)))
                .andExpect(status().isNotFound());
        httpPost(admin(), "/api/orders", orderJson(999999999L, "2020-01-10", "0.00", item(product, "1", "10.00", null)))
                .andExpect(status().isNotFound());
        httpPost(admin(), "/api/orders", "{\"clientId\":%d,\"orderDate\":\"10.01.2020\",\"items\":[]}".formatted(client))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("заказ для отключённого клиента оформить нельзя")
    void orderForInactiveClient() throws Exception {
        long product = createProduct(admin(), "10.00");
        long client = createClient(admin(), salesId(), 10);
        String unp = str(body(httpGet(admin(), "/api/clients/" + client)), "$.unp");
        httpPut(admin(), "/api/clients/" + client,
                "{\"name\":\"Test client\",\"unp\":\"%s\",\"segment\":\"B\",\"paymentTermsDays\":10,\"managerId\":%d,\"active\":false}"
                        .formatted(unp, salesId())).andExpect(status().isOk());

        httpPost(admin(), "/api/orders", orderJson(client, "2020-01-10", "0.00", item(product, "1", "10.00", null)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("жизненный цикл заказа: редактировать можно только NEW, отгрузить и отменить — по правилам")
    void orderLifecycleRules() throws Exception {
        String admin = admin();
        long product = createProduct(admin, "10.00");
        long other = createProduct(admin, "10.00");
        long client = createClient(admin, salesId(), 10);
        long order = createOrder(admin, client, "2020-01-10", "0.00", item(product, "1", "100.00", null));

        // редактирование нового заказа заменяет строки целиком
        String updated = body(httpPut(admin, "/api/orders/" + order,
                orderJson(client, "2020-01-11", "2.00", item(other, "3", "20.00", null))).andExpect(status().isOk()));
        assertThat(dec(updated, "$.total")).isEqualByComparingTo("60.00");
        assertThat(list(updated, "$.items")).hasSize(1);
        // нельзя сменить клиента
        long anotherClient = createClient(admin, salesId(), 10);
        httpPut(admin, "/api/orders/" + order, orderJson(anotherClient, "2020-01-11", "0.00", item(other, "1", "20.00", null)))
                .andExpect(status().isBadRequest());

        ship(admin, order);
        httpPost(admin, "/api/orders/" + order + "/ship", null).andExpect(status().isConflict());
        httpPut(admin, "/api/orders/" + order, orderJson(client, "2020-01-11", "0.00", item(other, "1", "20.00", null)))
                .andExpect(status().isConflict());

        // отмена отгруженного неоплаченного заказа удаляет его платёж
        httpPost(admin, "/api/orders/" + order + "/cancel", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        httpGet(admin, "/api/payments?orderId=" + order).andExpect(jsonPath("$.totalElements").value(0));
        httpPost(admin, "/api/orders/" + order + "/cancel", null).andExpect(status().isConflict());
        httpPost(admin, "/api/orders/" + order + "/ship", null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("оплаченный заказ отменить нельзя")
    void cannotCancelPaidOrder() throws Exception {
        String admin = admin();
        long product = createProduct(admin, "10.00");
        long client = createClient(admin, salesId(), 10);
        long order = createOrder(admin, client, "2020-01-10", "0.00", item(product, "1", "100.00", null));
        ship(admin, order);
        httpPost(admin, "/api/payments/" + paymentOf(admin, order) + "/pay", "{\"paidDate\":\"2020-01-12\"}")
                .andExpect(status().isOk());

        httpPost(admin, "/api/orders/" + order + "/cancel", null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("список заказов: недопустимые сортировка и статус, фильтр по клиенту")
    void orderListParameters() throws Exception {
        httpGet(admin(), "/api/orders?sort=bogus").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/orders?status=INVALID").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/orders?from=not-a-date").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/orders?clientId=999999999").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    // ------------------------------------------------------------------ платежи

    @Test
    @DisplayName("платёж: дата оплаты не из будущего и не раньше заказа; повторная оплата и права доступа")
    void paymentRules() throws Exception {
        String admin = admin();
        long product = createProduct(admin, "10.00");
        long client = createClient(admin, salesId(), 10);
        long order = createOrder(admin, client, "2020-01-10", "0.00", item(product, "1", "100.00", null));
        long payment;
        ship(admin, order);
        payment = paymentOf(admin, order);

        httpPost(admin, "/api/payments/" + payment + "/pay", "{\"paidDate\":\"2999-01-01\"}").andExpect(status().isBadRequest());
        httpPost(admin, "/api/payments/" + payment + "/pay", "{\"paidDate\":\"2019-12-31\"}").andExpect(status().isBadRequest());
        httpPost(sales(), "/api/payments/" + payment + "/pay", "{\"paidDate\":\"2020-01-15\"}").andExpect(status().isForbidden());

        httpGet(admin, "/api/payments?orderId=" + order + "&status=OVERDUE").andExpect(jsonPath("$.totalElements").value(1));
        httpGet(admin, "/api/payments?orderId=" + order + "&status=PAID").andExpect(jsonPath("$.totalElements").value(0));

        httpPost(analyst(), "/api/payments/" + payment + "/pay", "{\"paidDate\":\"2020-01-25\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.overdueDays").value(5)); // срок 2020-01-20, оплата 2020-01-25: опоздание 5 дней
        httpPost(admin, "/api/payments/" + payment + "/pay", null).andExpect(status().isConflict());
        httpGet(admin, "/api/payments?orderId=" + order + "&status=PAID").andExpect(jsonPath("$.totalElements").value(1));
        httpGet(admin, "/api/payments?status=BOGUS").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("платёж по неотгруженному (отменённому) заказу принять нельзя: платежа нет")
    void noPaymentForNewOrder() throws Exception {
        long product = createProduct(admin(), "10.00");
        long client = createClient(admin(), salesId(), 10);
        long order = createOrder(admin(), client, "2020-01-10", "0.00", item(product, "1", "100.00", null));

        httpGet(admin(), "/api/payments?orderId=" + order).andExpect(jsonPath("$.totalElements").value(0));
    }

    // ------------------------------------------------------------------ затраты

    @Test
    @DisplayName("пул затрат: дубликат — 409, отрицательная сумма — 400, неверный период — 400, изменение и удаление")
    void costPoolRules() throws Exception {
        String admin = admin();
        String name = "Pool-" + unique();
        String json = "{\"name\":\"%s\",\"period\":\"2020-05-10\",\"amount\":250.00,\"driverType\":\"ORDERS_COUNT\"}".formatted(name);
        long id = idOf(body(httpPost(admin, "/api/cost-pools", json).andExpect(status().isCreated())));

        httpPost(admin, "/api/cost-pools", json).andExpect(status().isConflict());
        httpPost(admin, "/api/cost-pools",
                "{\"name\":\"X\",\"period\":\"2020-05-01\",\"amount\":-1,\"driverType\":\"REVENUE\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.amount").exists());
        httpPost(admin, "/api/cost-pools",
                "{\"name\":\"X\",\"period\":\"2020-05-01\",\"amount\":10,\"driverType\":\"MAGIC\"}")
                .andExpect(status().isBadRequest());
        httpGet(admin, "/api/cost-pools?period=2020-13").andExpect(status().isBadRequest());

        httpPut(admin, "/api/cost-pools/" + id,
                "{\"name\":\"%s\",\"period\":\"2020-05-01\",\"amount\":300.00,\"driverType\":\"REVENUE\"}".formatted(name))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(300.00))
                .andExpect(jsonPath("$.driverType").value("REVENUE"));
        httpGet(admin, "/api/cost-pools?period=2020-05&driverType=REVENUE").andExpect(jsonPath("$.length()").value(1));
        httpGet(admin, "/api/cost-pools?period=2020-05&driverType=ORDERS_COUNT").andExpect(jsonPath("$.length()").value(0));

        httpDelete(admin, "/api/cost-pools/" + id).andExpect(status().isNoContent());
        httpGet(admin, "/api/cost-pools/" + id + "/allocations").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("распределение за месяц без пулов — 404; распределение пула без заказов даёт пустой результат")
    void allocationEdgeCases() throws Exception {
        httpPost(admin(), "/api/cost-pools/allocate?period=2019-05", null).andExpect(status().isNotFound());
        httpPost(admin(), "/api/cost-pools/allocate?period=2019-5x", null).andExpect(status().isBadRequest());

        long pool = idOf(body(httpPost(admin(), "/api/cost-pools",
                "{\"name\":\"Empty-" + unique() + "\",\"period\":\"2019-05-01\",\"amount\":100.00,\"driverType\":\"REVENUE\"}")
                .andExpect(status().isCreated())));
        httpPost(admin(), "/api/cost-pools/" + pool + "/allocate", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(0))
                .andExpect(jsonPath("$.allocatedTotal").value(0.00))
                .andExpect(jsonPath("$.difference").value(100.00));
    }

    // ------------------------------------------------------------------ параметры рентабельности

    @Test
    @DisplayName("рентабельность: неверный формат периода, обратный период, длинный период, ставка и сортировка вне допуска — 400")
    void profitabilityParameters() throws Exception {
        httpGet(admin(), "/api/profitability/summary?from=2026-13&to=2026-14").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/summary?from=2026-11&to=2026-09").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/summary?from=2018-01&to=2020-12").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/summary?from=2020-01&to=2020-01&rate=2").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/summary?from=2020-01&to=2020-01&rate=-0.5").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/summary?from=2020-01&to=2020-01&rate=abc").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/clients?from=2020-01&to=2020-01&sort=bogus").andExpect(status().isBadRequest());
        httpGet(admin(), "/api/profitability/clients/999999999?from=2020-01&to=2020-01").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("пустой период: сводка с нулями, а не ошибка")
    void emptyPeriod() throws Exception {
        httpGet(admin(), "/api/profitability/summary?from=2001-01&to=2001-02&rate=0")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientsCount").value(0))
                .andExpect(jsonPath("$.revenue").value(0.00))
                .andExpect(jsonPath("$.lossClientsCount").value(0))
                .andExpect(jsonPath("$.monthly.length()").value(2));
    }
}
