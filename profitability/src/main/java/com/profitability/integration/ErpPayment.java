package com.profitability.integration;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Оплата из ERP по отгрузке (externalOrderId = ErpShipment.externalId). */
public record ErpPayment(String externalOrderId, BigDecimal amount, LocalDate paidDate) {
}
