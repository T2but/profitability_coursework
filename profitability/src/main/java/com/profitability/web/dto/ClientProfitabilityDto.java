package com.profitability.web.dto;

import java.util.List;

public record ClientProfitabilityDto(ProfitabilityDto total, List<MonthPointDto> monthly) {
}
