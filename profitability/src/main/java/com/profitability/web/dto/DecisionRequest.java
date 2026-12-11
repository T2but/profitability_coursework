package com.profitability.web.dto;

import jakarta.validation.constraints.Size;

/** Комментарий к решению. Обязателен при отклонении и при одобрении с маржой ниже порога. */
public record DecisionRequest(@Size(max = 1000) String comment) {
}
