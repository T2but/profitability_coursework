package com.profitability.web.dto;

import java.math.BigDecimal;

public record MonthPointDto(String month, BigDecimal revenue, BigDecimal netProfit) {
}
