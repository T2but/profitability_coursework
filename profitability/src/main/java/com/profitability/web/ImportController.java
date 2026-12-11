package com.profitability.web;

import com.profitability.service.ImportService;
import com.profitability.web.dto.ErpStatusDto;
import com.profitability.web.dto.ImportRequest;
import com.profitability.web.dto.ImportResultDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Интеграция с внешней ERP: проверка доступности и импорт отгрузок и оплат. */
@RestController
@RequestMapping("/api/import")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
public class ImportController {

    private final ImportService imports;

    /** Доступна ли ERP (всегда отвечает 200, в теле - состояние). */
    @GetMapping("/erp/status")
    public ErpStatusDto status() {
        return imports.status();
    }

    /** Импорт отгрузок и оплат за период; при недоступности ERP - 502. */
    @PostMapping("/erp")
    public ImportResultDto run(@Valid @RequestBody ImportRequest request) {
        return imports.importFromErp(request.from(), request.to());
    }
}
