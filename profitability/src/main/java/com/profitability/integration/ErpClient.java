package com.profitability.integration;

import com.profitability.exception.ExternalServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * Клиент внешней учётной системы (ERP) по REST. Инициатор обмена - основное приложение.
 * Адрес и ключ: app.erp.base-url, app.erp.api-key. Недоступность и ошибки ERP превращаются
 * в ExternalServiceException (HTTP 502 для пользователя).
 */
@Component
public class ErpClient {

    private final RestClient client;
    private final String baseUrl;

    public ErpClient(@Value("${app.erp.base-url:http://localhost:8081}") String baseUrl,
                     @Value("${app.erp.api-key:erp-demo-key}") String apiKey) {
        this.baseUrl = baseUrl;
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("X-Api-Key", apiKey)
                .build();
    }

    public String baseUrl() {
        return baseUrl;
    }

    public List<ErpShipment> shipments(LocalDate from, LocalDate to) {
        List<ErpShipment> body = get("/erp/api/shipments?from={from}&to={to}",
                new ParameterizedTypeReference<List<ErpShipment>>() {
                }, from.toString(), to.toString());
        return body == null ? List.of() : body;
    }

    public List<ErpPayment> payments(LocalDate from, LocalDate to) {
        List<ErpPayment> body = get("/erp/api/payments?from={from}&to={to}",
                new ParameterizedTypeReference<List<ErpPayment>>() {
                }, from.toString(), to.toString());
        return body == null ? List.of() : body;
    }

    /** Проверка доступности ERP; возвращает null, если всё в порядке, иначе текст причины. */
    public String ping() {
        try {
            client.get().uri("/erp/api/health").retrieve().toBodilessEntity();
            return null;
        } catch (RuntimeException e) {
            return describe(e);
        }
    }

    private <T> T get(String uri, ParameterizedTypeReference<T> type, Object... vars) {
        try {
            return client.get().uri(uri, vars).retrieve().body(type);
        } catch (RuntimeException e) {
            throw new ExternalServiceException(describe(e), e);
        }
    }

    private String describe(RuntimeException e) {
        if (e instanceof ResourceAccessException) {
            return "ERP-система недоступна (" + baseUrl + "): запустите erp-emulator или проверьте адрес";
        }
        if (e instanceof RestClientResponseException r) {
            int code = r.getStatusCode().value();
            return "ERP-система вернула ошибку HTTP " + code + (code == 401 ? " (неверный API-ключ)" : "");
        }
        if (e instanceof RestClientException) {
            return "Ошибка обмена с ERP: " + e.getMessage();
        }
        return "Ошибка обращения к ERP: " + e.getMessage();
    }
}
