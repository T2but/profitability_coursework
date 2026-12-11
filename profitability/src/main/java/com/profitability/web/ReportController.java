package com.profitability.web;

import com.profitability.service.ReportService;
import com.profitability.web.dto.DiscountReportDto;
import com.profitability.web.dto.ProductReportRow;
import com.profitability.web.dto.ReceivablesReportDto;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/** Отчёты. Период from/to - месяцы yyyy-MM (по умолчанию три последних завершённых). */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reports;

    /** Дебиторская задолженность по срокам просрочки; asOf = yyyy-MM-dd (по умолчанию сегодня). */
    @GetMapping("/receivables")
    public ReceivablesReportDto receivables(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return reports.receivables(asOf);
    }

    @GetMapping("/products")
    public List<ProductReportRow> products(@RequestParam(required = false) String from,
                                           @RequestParam(required = false) String to) {
        return reports.products(from, to);
    }

    @GetMapping("/discounts")
    public DiscountReportDto discounts(@RequestParam(required = false) String from,
                                       @RequestParam(required = false) String to) {
        return reports.discounts(from, to);
    }

    @GetMapping("/profitability.csv")
    public ResponseEntity<byte[]> profitabilityCsv(@RequestParam(required = false) String from,
                                                   @RequestParam(required = false) String to,
                                                   @RequestParam(required = false) BigDecimal rate) {
        return csv(reports.profitabilityCsv(from, to, rate), "profitability.csv");
    }

    @GetMapping("/receivables.csv")
    public ResponseEntity<byte[]> receivablesCsv(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return csv(reports.receivablesCsv(asOf), "receivables.csv");
    }

    private static ResponseEntity<byte[]> csv(byte[] body, String filename) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(body);
    }
}
