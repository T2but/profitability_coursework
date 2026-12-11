package com.erp.emulator.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Отгрузка клиенту (по УНП) с товарными строками (по артикулу). */
public record ShipmentDto(String externalId, String clientUnp, LocalDate shipmentDate,
                          BigDecimal deliveryCost, List<ShipmentLineDto> lines) {
}
