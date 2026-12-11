package com.profitability.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** total - сумма по строкам со скидками (без доставки). items = null в списках. externalId - номер в ERP или null. */
public record OrderDto(Long id, Long clientId, String clientName, LocalDate orderDate,
                       BigDecimal deliveryCost, String status, BigDecimal total, List<OrderItemDto> items,
                       String externalId) {
}
