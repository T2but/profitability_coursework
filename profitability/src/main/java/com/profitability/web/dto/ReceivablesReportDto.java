package com.profitability.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Дебиторская задолженность на дату с разбивкой по срокам просрочки и по клиентам. */
public record ReceivablesReportDto(LocalDate asOf, BigDecimal total, BigDecimal overdueTotal,
                                   List<Bucket> buckets, List<ClientRow> clients) {

    public record Bucket(String label, BigDecimal amount, int payments) {
    }

    public record ClientRow(Long clientId, String clientName, BigDecimal total, BigDecimal overdue,
                            long maxOverdueDays, int payments) {
    }
}
