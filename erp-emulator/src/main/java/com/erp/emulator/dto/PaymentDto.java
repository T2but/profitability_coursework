package com.erp.emulator.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Поступление оплаты по отгрузке (externalOrderId = externalId отгрузки). */
public record PaymentDto(String externalOrderId, BigDecimal amount, LocalDate paidDate) {
}
