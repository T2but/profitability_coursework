package com.profitability.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Вход, роли и права доступа (интеграция: контроллеры + Spring Security + БД)")
class AuthAndAccessIntegrationTest extends IntegrationTestBase {

    // ------------------------------------------------------------------ вход

    @Test
    @DisplayName("вход с верным паролем возвращает JWT, роль и данные пользователя")
    void loginSuccess() throws Exception {
        httpPost(null, "/api/auth/login", "{\"login\":\"admin\",\"password\":\"Admin123!\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.login").value("admin"));
    }

    @Test
    @DisplayName("неверный пароль — 401 в едином формате ошибки")
    void loginWrongPassword() throws Exception {
        httpPost(null, "/api/auth/login", "{\"login\":\"admin\",\"password\":\"wrong\"}")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("неизвестный логин — 401 (сообщение не раскрывает, существует ли пользователь)")
    void loginUnknownUser() throws Exception {
        String unknown = body(httpPost(null, "/api/auth/login", "{\"login\":\"nobody-" + unique() + "\",\"password\":\"x\"}")
                .andExpect(status().isUnauthorized()));
        String wrongPass = body(httpPost(null, "/api/auth/login", "{\"login\":\"admin\",\"password\":\"x\"}")
                .andExpect(status().isUnauthorized()));
        assertThat(str(unknown, "$.message")).isEqualTo(str(wrongPass, "$.message"));
    }

    @Test
    @DisplayName("пустой логин или пароль — 400 с описанием полей")
    void loginValidation() throws Exception {
        httpPost(null, "/api/auth/login", "{\"login\":\"\",\"password\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.login").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

    @Test
    @DisplayName("запрос к API без токена — 401")
    void noToken() throws Exception {
        httpGet(null, "/api/clients").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("недействительный токен — 401")
    void invalidToken() throws Exception {
        httpGet("garbage.token.value", "/api/clients").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("/api/auth/me возвращает текущего пользователя по токену")
    void me() throws Exception {
        httpGet(analyst(), "/api/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.login").value("analyst"))
                .andExpect(jsonPath("$.role").value("ANALYST"));
    }

    @Test
    @DisplayName("документация API доступна без токена")
    void publicEndpoints() throws Exception {
        httpGet(null, "/v3/api-docs").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ права по ролям

    @Test
    @DisplayName("менеджер по продажам не может изменять справочник товаров")
    void salesCannotCreateProduct() throws Exception {
        httpPost(sales(), "/api/products", "{\"sku\":\"X-1\",\"name\":\"X\",\"unit\":\"pcs\",\"unitCost\":1.00}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("менеджер по продажам не имеет доступа к затратам, импорту и пользователям")
    void salesCannotAccessAnalystAdminAreas() throws Exception {
        httpGet(sales(), "/api/cost-pools").andExpect(status().isForbidden());
        httpGet(sales(), "/api/users").andExpect(status().isForbidden());
        httpGet(sales(), "/api/import/erp/status").andExpect(status().isForbidden());
        httpPost(sales(), "/api/import/erp", "{\"from\":\"2020-03-01\",\"to\":\"2020-03-02\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("аналитик не может оформлять заказы и создавать клиентов")
    void analystCannotSell() throws Exception {
        httpPost(analyst(), "/api/orders", orderJson(1L, "2020-01-10", "0.00", item(1L, "1", "10.00", null)))
                .andExpect(status().isForbidden());
        httpPost(analyst(), "/api/clients",
                "{\"name\":\"X\",\"unp\":\"123456789\",\"segment\":\"A\",\"paymentTermsDays\":10,\"managerId\":1}")
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("только администратор управляет пользователями")
    void onlyAdminManagesUsers() throws Exception {
        String json = "{\"login\":\"u-" + unique() + "\",\"password\":\"Passw0rd!x\",\"fullName\":\"X\",\"role\":\"SALES\"}";
        httpPost(analyst(), "/api/users", json).andExpect(status().isForbidden());
        httpPost(sales(), "/api/users", json).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ изоляция данных менеджеров

    @Test
    @DisplayName("менеджер по продажам видит только своих клиентов и не может открыть чужого")
    void salesSeesOnlyOwnClients() throws Exception {
        long salesId = salesId();
        String login2 = "sales2-" + unique();
        long sales2 = idOf(body(httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"Second seller\",\"role\":\"SALES\"}".formatted(login2))
                .andExpect(status().is2xxSuccessful())));
        long mine = createClient(admin(), salesId, 10);
        long foreign = createClient(admin(), sales2, 10);

        String listing = body(httpGet(sales(), "/api/clients?size=200").andExpect(status().isOk()));
        List<Object> managers = list(listing, "$.content[*].managerId");
        List<Object> ids = list(listing, "$.content[*].id");

        assertThat(managers).isNotEmpty().allSatisfy(m -> assertThat(((Number) m).longValue()).isEqualTo(salesId));
        assertThat(ids).extracting(o -> ((Number) o).longValue()).contains(mine).doesNotContain(foreign);
        httpGet(sales(), "/api/clients/" + foreign).andExpect(status().isForbidden());
        httpGet(sales(), "/api/clients/" + mine).andExpect(status().isOk());
        httpGet(admin(), "/api/clients/" + foreign).andExpect(status().isOk());
    }

    @Test
    @DisplayName("менеджер по продажам не может оформить заказ для чужого клиента")
    void salesCannotOrderForForeignClient() throws Exception {
        long product = createProduct(admin(), "10.00");
        String login2 = "sales3-" + unique();
        long sales2 = idOf(body(httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"Third seller\",\"role\":\"SALES\"}".formatted(login2))
                .andExpect(status().is2xxSuccessful())));
        long foreign = createClient(admin(), sales2, 10);

        httpPost(sales(), "/api/orders", orderJson(foreign, "2020-01-10", "0.00", item(product, "1", "20.00", null)))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ пользователи

    @Test
    @DisplayName("администратор создаёт пользователя, и тот может войти")
    void createUserAndLogin() throws Exception {
        String login = "newuser-" + unique();
        httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"New User\",\"role\":\"ANALYST\"}".formatted(login))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("ANALYST"))
                .andExpect(jsonPath("$.active").value(true));

        assertThat(login(login, "Passw0rd!x")).isNotBlank();
    }

    @Test
    @DisplayName("логин должен быть уникальным — 409")
    void duplicateLogin() throws Exception {
        httpPost(admin(), "/api/users",
                "{\"login\":\"admin\",\"password\":\"Passw0rd!x\",\"fullName\":\"Dup\",\"role\":\"SALES\"}")
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("слишком короткий пароль и неизвестная роль отвергаются — 400")
    void userValidation() throws Exception {
        httpPost(admin(), "/api/users",
                "{\"login\":\"short-" + unique() + "\",\"password\":\"123\",\"fullName\":\"X\",\"role\":\"SALES\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
        httpPost(admin(), "/api/users",
                "{\"login\":\"role-" + unique() + "\",\"password\":\"Passw0rd!x\",\"fullName\":\"X\",\"role\":\"BOSS\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("отключённый пользователь не может войти; смена пароля вступает в силу")
    void deactivateAndChangePassword() throws Exception {
        String login = "temp-" + unique();
        long id = idOf(body(httpPost(admin(), "/api/users",
                "{\"login\":\"%s\",\"password\":\"Passw0rd!x\",\"fullName\":\"Temp\",\"role\":\"SALES\"}".formatted(login))
                .andExpect(status().is2xxSuccessful())));

        httpPut(admin(), "/api/users/" + id,
                "{\"fullName\":\"Temp\",\"role\":\"SALES\",\"active\":true,\"newPassword\":\"NewPassw0rd!y\"}")
                .andExpect(status().isOk());
        httpPost(null, "/api/auth/login", "{\"login\":\"%s\",\"password\":\"Passw0rd!x\"}".formatted(login))
                .andExpect(status().isUnauthorized());
        assertThat(login(login, "NewPassw0rd!y")).isNotBlank();

        httpPut(admin(), "/api/users/" + id, "{\"fullName\":\"Temp\",\"role\":\"SALES\",\"active\":false}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        httpPost(null, "/api/auth/login", "{\"login\":\"%s\",\"password\":\"NewPassw0rd!y\"}".formatted(login))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("администратор не может отключить себя или сменить свою роль")
    void adminCannotLockSelfOut() throws Exception {
        long adminId = userId("admin");
        httpPut(admin(), "/api/users/" + adminId, "{\"fullName\":\"Admin\",\"role\":\"ADMIN\",\"active\":false}")
                .andExpect(status().isConflict());
        httpPut(admin(), "/api/users/" + adminId, "{\"fullName\":\"Admin\",\"role\":\"SALES\",\"active\":true}")
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("изменение несуществующего пользователя — 404")
    void updateUnknownUser() throws Exception {
        httpPut(admin(), "/api/users/999999999", "{\"fullName\":\"X\",\"role\":\"SALES\",\"active\":true}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString("999999999")));
    }
}
