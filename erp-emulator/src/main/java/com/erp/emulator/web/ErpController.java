package com.erp.emulator.web;

import com.erp.emulator.data.ErpDataGenerator;
import com.erp.emulator.dto.PaymentDto;
import com.erp.emulator.dto.ShipmentDto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** REST-интерфейс «ERP»: отгрузки и оплаты за период (даты в формате yyyy-MM-dd). */
@RestController
@RequestMapping("/erp/api")
public class ErpController {

    private static final int MAX_DAYS = 93;

    private final ErpDataGenerator generator = new ErpDataGenerator();

    /** Проверка доступности (без ключа). */
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "system", "ERP-эмулятор");
    }

    /** Отгрузки, выполненные в диапазоне from..to. */
    @GetMapping("/shipments")
    public List<ShipmentDto> shipments(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        check(from, to);
        return generator.shipments(from, to);
    }

    /** Оплаты по отгрузкам, выполненным в диапазоне from..to (оплаты в будущем не выдаются). */
    @GetMapping("/payments")
    public List<PaymentDto> payments(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        check(from, to);
        return generator.payments(from, to, LocalDate.now());
    }

    private static void check(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Параметр from позже to");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) {
            throw new IllegalArgumentException("Период не может быть длиннее " + MAX_DAYS + " дней");
        }
    }
}
