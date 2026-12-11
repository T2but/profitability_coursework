package com.profitability.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** status: PAID, UNPAID (срок не наступил) или OVERDUE; overdueDays - дни просрочки (для оплаченных - опоздание). */
public record PaymentDto(Long id, Long orderId, Long clientId, String clientName, BigDecimal amount,
                         LocalDate dueDate, LocalDate paidDate, String status, long overdueDays) {
}
