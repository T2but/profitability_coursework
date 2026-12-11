package com.profitability.web;

import com.profitability.domain.enums.DriverType;
import com.profitability.service.CostService;
import com.profitability.web.dto.AllocationDto;
import com.profitability.web.dto.AllocationResult;
import com.profitability.web.dto.CostPoolDto;
import com.profitability.web.dto.CostPoolRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/cost-pools")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
public class CostController {

    private final CostService costs;

    /** period = yyyy-MM (необязательно), driverType = ORDERS_COUNT | REVENUE | LINES_COUNT. */
    @GetMapping
    public List<CostPoolDto> list(@RequestParam(required = false) String period,
                                  @RequestParam(required = false) DriverType driverType) {
        return costs.list(period, driverType);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CostPoolDto create(@Valid @RequestBody CostPoolRequest request) {
        return costs.create(request);
    }

    @PutMapping("/{id}")
    public CostPoolDto update(@PathVariable Long id, @Valid @RequestBody CostPoolRequest request) {
        return costs.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        costs.delete(id);
    }

    @GetMapping("/{id}/allocations")
    public List<AllocationDto> allocations(@PathVariable Long id) {
        return costs.allocationsOf(id);
    }

    /** Распределить один пул по клиентам. */
    @PostMapping("/{id}/allocate")
    public AllocationResult allocate(@PathVariable Long id) {
        return costs.allocate(id);
    }

    /** Распределить все пулы месяца (period = yyyy-MM). */
    @PostMapping("/allocate")
    public List<AllocationResult> allocatePeriod(@RequestParam String period) {
        return costs.allocatePeriod(period);
    }
}
