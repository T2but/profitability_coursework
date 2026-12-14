package com.profitability.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Сквозной пользовательский сценарий основной функции системы: от оформления заказов до расчёта рентабельности.
 * Данные относятся к январю 2020 года, чтобы не пересекаться с демо-данными (2026 год) и другими тестами.
 *
 * Клиент 1: заказ 10 × 100 (скидка 10 %) + 5 × 80, доставка 5 → выручка 1300, себестоимость 800, маржа 495.
 * Клиент 2: заказ 1 × 50 при себестоимости 60 → выручка 50, маржа −10.
 * Пул «Аренда» 100 BYN по выручке: 96,30 и 3,70.
 */
@DisplayName("Сценарий: заказ → отгрузка → оплата → затраты ABC → рентабельность → отчёты")
class ProfitabilityScenarioIntegrationTest extends IntegrationTestBase {

    private static final String PERIOD = "from=2020-01&to=2020-01";

    private long c1;
    private long c2;
    private long o1;
    private long o2;

    private void prepareData() throws Exception {
        String admin = admin();
        long sales = salesId();
        long p1 = createProduct(admin, "60.00");
        long p2 = createProduct(admin, "40.00");
        c1 = createClient(admin, sales, 10);
        c2 = createClient(admin, sales, 10);

        o1 = createOrder(admin, c1, "2020-01-10", "5.00", item(p1, "10", "100.00", "10.00"), item(p2, "5", "80.00", null));
        o2 = createOrder(admin, c2, "2020-01-15", "0.00", item(p1, "1", "50.00", null));
        ship(admin, o1);
        ship(admin, o2);
    }

    @Test
    @DisplayName("заказ: сумма со скидками, отгрузка создаёт платёж со сроком «дата + отсрочка»")
    void orderAndShipment() throws Exception {
        prepareData();

        String order = body(httpGet(admin(), "/api/orders/" + o1).andExpect(status().isOk()));
        assertThat(dec(order, "$.total")).isEqualByComparingTo("1300.00");
        assertThat(str(order, "$.status")).isEqualTo("SHIPPED");
        assertThat(list(order, "$.items")).hasSize(2);

        String payments = body(httpGet(admin(), "/api/payments?orderId=" + o1).andExpect(status().isOk()));
        assertThat(dec(payments, "$.content[0].amount")).isEqualByComparingTo("1300.00"); // без доставки
        assertThat(str(payments, "$.content[0].dueDate")).isEqualTo("2020-01-20");
        assertThat(str(payments, "$.content[0].status")).isEqualTo("OVERDUE");
    }

    @Test
    @DisplayName("распределение пула по выручке: 96,30 и 3,70, остаток округления нулевой")
    void costAllocation() throws Exception {
        prepareData();
        long pool = idOf(body(httpPost(admin(), "/api/cost-pools",
                "{\"name\":\"Rent-" + unique() + "\",\"period\":\"2020-01-15\",\"amount\":100.00,\"driverType\":\"REVENUE\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.period").value("2020-01-01"))));

        httpPost(admin(), "/api/cost-pools/" + pool + "/allocate", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.rows[0].clientId").value(c1))
                .andExpect(jsonPath("$.rows[0].allocatedAmount").value(96.30))
                .andExpect(jsonPath("$.rows[1].allocatedAmount").value(3.70))
                .andExpect(jsonPath("$.allocatedTotal").value(100.00))
                .andExpect(jsonPath("$.difference").value(0.00));

        // повторное распределение заменяет прежнее, а не удваивает
        httpPost(admin(), "/api/cost-pools/" + pool + "/allocate", null).andExpect(status().isOk());
        String rows = body(httpGet(admin(), "/api/cost-pools/" + pool + "/allocations").andExpect(status().isOk()));
        assertThat(list(rows, "$")).hasSize(2);

        // пул в списке показывает итог распределения
        String pools = body(httpGet(admin(), "/api/cost-pools?period=2020-01").andExpect(status().isOk()));
        List<Object> totals = list(pools, "$[?(@.id==" + pool + ")].allocatedTotal");
        assertThat(new BigDecimal(totals.get(0).toString())).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("рентабельность клиентов: маржа, ABC, чистая прибыль, класс Парето, убыточность")
    void profitabilityPerClient() throws Exception {
        prepareData();
        allocatePool();
        payFirstOrderOnTime();

        String rows = body(httpGet(analyst(), "/api/profitability/clients?" + PERIOD + "&rate=0")
                .andExpect(status().isOk()));

        assertThat(list(rows, "$")).hasSize(2);
        // по умолчанию сортировка по чистой прибыли по убыванию: сначала клиент 1
        assertThat(((Number) com.jayway.jsonpath.JsonPath.read(rows, "$[0].clientId")).longValue()).isEqualTo(c1);
        assertThat(dec(rows, "$[0].revenue")).isEqualByComparingTo("1300.00");
        assertThat(dec(rows, "$[0].cogs")).isEqualByComparingTo("800.00");
        assertThat(dec(rows, "$[0].delivery")).isEqualByComparingTo("5.00");
        assertThat(dec(rows, "$[0].grossMargin")).isEqualByComparingTo("495.00");
        assertThat(dec(rows, "$[0].abcCost")).isEqualByComparingTo("96.30");
        assertThat(dec(rows, "$[0].receivablesCost")).isEqualByComparingTo("0.00");
        assertThat(dec(rows, "$[0].netProfit")).isEqualByComparingTo("398.70");
        assertThat(dec(rows, "$[0].profitabilityPct")).isEqualByComparingTo("30.67");
        assertThat(str(rows, "$[0].abcClass")).isEqualTo("A");
        assertThat((Boolean) com.jayway.jsonpath.JsonPath.read(rows, "$[0].loss")).isFalse();

        assertThat(dec(rows, "$[1].grossMargin")).isEqualByComparingTo("-10.00");
        assertThat(dec(rows, "$[1].abcCost")).isEqualByComparingTo("3.70");
        assertThat(dec(rows, "$[1].netProfit")).isEqualByComparingTo("-13.70");
        assertThat(dec(rows, "$[1].profitabilityPct")).isEqualByComparingTo("-27.40");
        assertThat(str(rows, "$[1].abcClass")).isEqualTo("C");
        assertThat((Boolean) com.jayway.jsonpath.JsonPath.read(rows, "$[1].loss")).isTrue();
    }

    @Test
    @DisplayName("стоимость дебиторки: у неоплаченного платежа растёт со ставкой, у оплаченного в срок равна нулю")
    void receivablesCostDependsOnRate() throws Exception {
        prepareData();
        payFirstOrderOnTime();

        String zero = body(httpGet(analyst(), "/api/profitability/clients?" + PERIOD + "&rate=0&sort=name")
                .andExpect(status().isOk()));
        String rate = body(httpGet(analyst(), "/api/profitability/clients?" + PERIOD + "&rate=0.18&sort=revenue,desc")
                .andExpect(status().isOk()));

        assertThat(dec(zero, "$[0].receivablesCost")).isEqualByComparingTo("0.00");
        assertThat(dec(rate, "$[0].receivablesCost")).isEqualByComparingTo("0.00");   // клиент 1 оплатил в срок
        assertThat(dec(rate, "$[1].receivablesCost")).isGreaterThan(BigDecimal.ZERO); // клиент 2 не платит с января 2020
    }

    @Test
    @DisplayName("фильтры: только убыточные, класс, поиск; детализация клиента с динамикой по месяцам")
    void filtersAndDetail() throws Exception {
        prepareData();
        allocatePool();

        String loss = body(httpGet(admin(), "/api/profitability/clients?" + PERIOD + "&rate=0&onlyLoss=true")
                .andExpect(status().isOk()));
        assertThat(list(loss, "$")).hasSize(1);
        assertThat(dec(loss, "$[0].netProfit")).isLessThan(BigDecimal.ZERO);

        String classA = body(httpGet(admin(), "/api/profitability/clients?" + PERIOD + "&rate=0&abcClass=A")
                .andExpect(status().isOk()));
        assertThat(list(classA, "$")).hasSize(1);

        String detail = body(httpGet(admin(), "/api/profitability/clients/" + c1 + "?" + PERIOD + "&rate=0")
                .andExpect(status().isOk()));
        assertThat(dec(detail, "$.total.netProfit")).isEqualByComparingTo("398.70");
        assertThat(list(detail, "$.monthly")).hasSize(1);
        assertThat(str(detail, "$.monthly[0].month")).isEqualTo("2020-01");
    }

    @Test
    @DisplayName("сводка по портфелю: итоги, классы, число убыточных, топы, динамика")
    void portfolioSummary() throws Exception {
        prepareData();
        allocatePool();

        httpGet(analyst(), "/api/profitability/summary?" + PERIOD + "&rate=0")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revenue").value(1350.00))
                .andExpect(jsonPath("$.grossMargin").value(485.00))
                .andExpect(jsonPath("$.abcCost").value(100.00))
                .andExpect(jsonPath("$.receivablesCost").value(0.00))
                .andExpect(jsonPath("$.netProfit").value(385.00))
                .andExpect(jsonPath("$.profitabilityPct").value(28.52))
                .andExpect(jsonPath("$.clientsCount").value(2))
                .andExpect(jsonPath("$.lossClientsCount").value(1))
                .andExpect(jsonPath("$.classCounts.A").value(1))
                .andExpect(jsonPath("$.classCounts.B").value(0))
                .andExpect(jsonPath("$.classCounts.C").value(1))
                .andExpect(jsonPath("$.topProfitable[0].clientId").value(c1))
                .andExpect(jsonPath("$.topLoss[0].clientId").value(c2))
                .andExpect(jsonPath("$.monthly.length()").value(1))
                .andExpect(jsonPath("$.monthly[0].month").value("2020-01"));
    }

    @Test
    @DisplayName("менеджер по продажам видит рентабельность только своих клиентов")
    void salesSeesOnlyOwnProfitability() throws Exception {
        prepareData();
        String login2 = "sales4-" + unique();
        long sales2 = idOf(body(httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"Other seller\",\"role\":\"SALES\"}".formatted(login2))
                .andExpect(status().is2xxSuccessful())));
        long product = createProduct(admin(), "10.00");
        long foreign = createClient(admin(), sales2, 10);
        long foreignOrder = createOrder(admin(), foreign, "2020-01-12", "0.00", item(product, "1", "100.00", null));
        ship(admin(), foreignOrder);

        String asAdmin = body(httpGet(admin(), "/api/profitability/clients?" + PERIOD + "&rate=0").andExpect(status().isOk()));
        String asSales = body(httpGet(sales(), "/api/profitability/clients?" + PERIOD + "&rate=0").andExpect(status().isOk()));

        assertThat(list(asAdmin, "$")).hasSize(3);
        assertThat(list(asSales, "$")).hasSize(2);
        httpGet(sales(), "/api/profitability/clients/" + foreign + "?" + PERIOD).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("не отгруженные и отменённые заказы в расчёт не входят")
    void newAndCancelledOrdersExcluded() throws Exception {
        String admin = admin();
        long product = createProduct(admin, "10.00");
        long client = createClient(admin, salesId(), 10);
        createOrder(admin, client, "2020-01-05", "0.00", item(product, "1", "100.00", null)); // остаётся NEW
        long cancelled = createOrder(admin, client, "2020-01-06", "0.00", item(product, "1", "100.00", null));
        ship(admin, cancelled);
        httpPost(admin, "/api/orders/" + cancelled + "/cancel", null).andExpect(status().isOk());

        String rows = body(httpGet(admin, "/api/profitability/clients?" + PERIOD + "&rate=0&q=" + "Test").andExpect(status().isOk()));
        List<Object> mine = list(rows, "$[?(@.clientId==" + client + ")]");

        assertThat(mine).isEmpty();
    }

    @Test
    @DisplayName("отчёт по дебиторке: просрочка на дату, разбивка по клиентам, CSV")
    void receivablesReport() throws Exception {
        prepareData();
        payFirstOrderOnTime();

        String report = body(httpGet(analyst(), "/api/reports/receivables?asOf=2020-02-01").andExpect(status().isOk()));
        List<Object> days = list(report, "$.clients[?(@.clientId==" + c2 + ")].maxOverdueDays");
        List<Object> overdue = list(report, "$.clients[?(@.clientId==" + c2 + ")].overdue");

        assertThat(((Number) days.get(0)).intValue()).isEqualTo(7); // срок 2020-01-25, на 2020-02-01 просрочка 7 дней
        assertThat(new BigDecimal(overdue.get(0).toString())).isEqualByComparingTo("50.00");
        assertThat(list(report, "$.clients[?(@.clientId==" + c1 + ")]")).isEmpty(); // клиент 1 всё оплатил

        httpGet(analyst(), "/api/reports/receivables.csv?asOf=2020-02-01")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"));
    }

    @Test
    @DisplayName("выгрузка рентабельности в CSV: BOM, разделитель «;», запятая в числах")
    void profitabilityCsv() throws Exception {
        prepareData();
        allocatePool();
        payFirstOrderOnTime();

        var result = httpGet(analyst(), "/api/reports/profitability.csv?" + PERIOD + "&rate=0")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andReturn().getResponse();
        String csv = result.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFF");
        assertThat(csv).contains(";");
        assertThat(csv).contains("398,70");
        assertThat(result.getHeader("Content-Disposition")).contains("profitability.csv");
    }

    @Test
    @DisplayName("отчёт по товарам: количество, выручка и маржа по номенклатуре")
    void productsReport() throws Exception {
        prepareData();

        String rows = body(httpGet(analyst(), "/api/reports/products?" + PERIOD).andExpect(status().isOk()));
        // товар p1: 10 + 1 = 11 шт; выручка 900 + 50 = 950; себестоимость 660; маржа 290
        List<Object> revenue = list(rows, "$[?(@.quantity==11)].revenue");

        assertThat(revenue).isNotEmpty();
        assertThat(new BigDecimal(revenue.get(0).toString())).isEqualByComparingTo("950.00");
    }

    // ------------------------------------------------------------------ шаги сценария

    private void allocatePool() throws Exception {
        long pool = idOf(body(httpPost(admin(), "/api/cost-pools",
                "{\"name\":\"Rent-" + unique() + "\",\"period\":\"2020-01-01\",\"amount\":100.00,\"driverType\":\"REVENUE\"}")
                .andExpect(status().isCreated())));
        httpPost(admin(), "/api/cost-pools/" + pool + "/allocate", null).andExpect(status().isOk());
    }

    private void payFirstOrderOnTime() throws Exception {
        long payment = paymentOf(admin(), o1);
        httpPost(analyst(), "/api/payments/" + payment + "/pay", "{\"paidDate\":\"2020-01-20\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.overdueDays").value(0));
        httpGet(admin(), "/api/orders/" + o1).andExpect(jsonPath("$.status").value("PAID"));
    }
}
