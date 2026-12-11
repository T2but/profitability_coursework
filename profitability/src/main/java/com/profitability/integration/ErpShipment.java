package com.profitability.integration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Отгрузка из ERP: клиент по УНП, externalId - уникальный номер в ERP. */
public record ErpShipment(String externalId, String clientUnp, LocalDate shipmentDate,
                          BigDecimal deliveryCost, List<ErpShipmentLine> lines) {
}
