package com.profitability.web.dto;

import java.time.LocalDate;
import java.util.List;

/** Итог импорта из ERP. skipped - записи, которые не загружены, с причиной. */
public record ImportResultDto(LocalDate from, LocalDate to,
                              int shipmentsReceived, int ordersCreated, int ordersAlreadyImported,
                              int paymentsReceived, int paymentsRegistered, int paymentsAlreadyRegistered,
                              int reallocatedPools, List<String> affectedMonths, List<Skipped> skipped) {

    /** kind: SHIPMENT или PAYMENT. */
    public record Skipped(String kind, String externalId, String reason) {
    }
}
