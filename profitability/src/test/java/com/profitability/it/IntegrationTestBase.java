package com.profitability.it;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Основа интеграционных тестов: полное приложение (контроллеры, безопасность JWT, сервисы, JPA) и реальная
 * PostgreSQL-база profitability_test. Каждый тест выполняется в транзакции, которая откатывается в конце,
 * поэтому данные тестов не накапливаются и тесты не влияют друг на друга.
 * Стартовые пользователи admin / analyst / sales создаёт DataInitializer при первом запуске контекста.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
abstract class IntegrationTestBase {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final Map<String, String> TOKENS = new ConcurrentHashMap<>();

    @Autowired
    private WebApplicationContext context;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // ------------------------------------------------------------------ вход

    protected String login(String login, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"%s\",\"password\":\"%s\"}".formatted(login, password)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.token");
    }

    private String cached(String login, String password) throws Exception {
        String token = TOKENS.get(login);
        if (token == null) {
            token = login(login, password);
            TOKENS.put(login, token);
        }
        return token;
    }

    protected String admin() throws Exception {
        return cached("admin", "Admin123!");
    }

    protected String analyst() throws Exception {
        return cached("analyst", "Analyst123!");
    }

    protected String sales() throws Exception {
        return cached("sales", "Sales123!");
    }

    // ------------------------------------------------------------------ HTTP

    private ResultActions run(MockHttpServletRequestBuilder rb, String token, String json) throws Exception {
        if (token != null) {
            rb.header("Authorization", "Bearer " + token);
        }
        if (json != null) {
            rb.contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8").content(json);
        }
        return mvc.perform(rb);
    }

    protected ResultActions httpGet(String token, String url) throws Exception {
        return run(get(url), token, null);
    }

    protected ResultActions httpPost(String token, String url, String json) throws Exception {
        return run(post(url), token, json);
    }

    protected ResultActions httpPut(String token, String url, String json) throws Exception {
        return run(put(url), token, json);
    }

    protected ResultActions httpDelete(String token, String url) throws Exception {
        return run(delete(url), token, null);
    }

    protected static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ разбор ответов

    protected static long idOf(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    protected static BigDecimal dec(String json, String path) {
        Object v = JsonPath.read(json, path);
        return new BigDecimal(String.valueOf(v));
    }

    protected static String str(String json, String path) {
        Object v = JsonPath.read(json, path);
        return v == null ? null : String.valueOf(v);
    }

    protected static List<Object> list(String json, String path) {
        return JsonPath.read(json, path);
    }

    // ------------------------------------------------------------------ данные

    protected static String unique() {
        return Long.toString(System.nanoTime(), 36) + SEQ.incrementAndGet();
    }

    protected static String randomUnp() {
        return "7" + String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
    }

    protected long userId(String login) throws Exception {
        String json = body(httpGet(admin(), "/api/users").andExpect(status().isOk()));
        List<Object> ids = list(json, "$[?(@.login=='" + login + "')].id");
        return ((Number) ids.get(0)).longValue();
    }

    protected long salesId() throws Exception {
        return userId("sales");
    }

    protected long createProduct(String token, String sku, String unitCost) throws Exception {
        String json = """
                {"sku":"%s","name":"Test product %s","unit":"pcs","unitCost":%s}""".formatted(sku, sku, unitCost);
        return idOf(body(httpPost(token, "/api/products", json).andExpect(status().is2xxSuccessful())));
    }

    protected long createProduct(String token, String unitCost) throws Exception {
        return createProduct(token, "T-" + unique(), unitCost);
    }

    protected long createClient(String token, long managerId, int termsDays, String unp) throws Exception {
        String json = """
                {"name":"Test client %s","unp":"%s","segment":"B","paymentTermsDays":%d,"managerId":%d}"""
                .formatted(unp, unp, termsDays, managerId);
        return idOf(body(httpPost(token, "/api/clients", json).andExpect(status().is2xxSuccessful())));
    }

    protected long createClient(String token, long managerId, int termsDays) throws Exception {
        return createClient(token, managerId, termsDays, randomUnp());
    }

    protected static String item(long productId, String qty, String price, String discount) {
        return "{\"productId\":%d,\"quantity\":%s,\"price\":%s,\"discountPct\":%s}"
                .formatted(productId, qty, price, discount == null ? "null" : discount);
    }

    protected static String orderJson(long clientId, String date, String delivery, String... items) {
        return "{\"clientId\":%d,\"orderDate\":\"%s\",\"deliveryCost\":%s,\"items\":[%s]}"
                .formatted(clientId, date, delivery, String.join(",", items));
    }

    protected long createOrder(String token, long clientId, String date, String delivery, String... items) throws Exception {
        String json = orderJson(clientId, date, delivery, items);
        return idOf(body(httpPost(token, "/api/orders", json).andExpect(status().is2xxSuccessful())));
    }

    protected void ship(String token, long orderId) throws Exception {
        httpPost(token, "/api/orders/" + orderId + "/ship", null).andExpect(status().isOk());
    }

    protected long paymentOf(String token, long orderId) throws Exception {
        String json = body(httpGet(token, "/api/payments?orderId=" + orderId).andExpect(status().isOk()));
        return ((Number) JsonPath.read(json, "$.content[0].id")).longValue();
    }
}
