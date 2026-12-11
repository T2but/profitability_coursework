package com.profitability.web.dto;

import java.time.LocalDate;

/** paidDate: null = сегодня. */
public record PayRequest(LocalDate paidDate) {
}
