package com.profitability.web;

import com.profitability.domain.enums.RequestStatus;
import com.profitability.service.DiscountService;
import com.profitability.web.dto.DecisionRequest;
import com.profitability.web.dto.DiscountDto;
import com.profitability.web.dto.DiscountForm;
import com.profitability.web.dto.PageResponse;
import com.profitability.web.dto.SimulationDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/discounts")
@RequiredArgsConstructor
public class DiscountController {

    private final DiscountService discounts;

    /** Симуляция скидки без сохранения: маржа, рекомендация, максимально допустимая скидка, кривая. */
    @PostMapping("/simulate")
    public SimulationDto simulate(@Valid @RequestBody DiscountForm form) {
        return discounts.simulate(form);
    }

    /** Подача заявки на скидку менеджером. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public DiscountDto create(@Valid @RequestBody DiscountForm form) {
        return discounts.create(form);
    }

    /** status = PENDING | APPROVED | REJECTED; sort = createdAt,desc | status | discount | margin | id. */
    @GetMapping
    public PageResponse<DiscountDto> search(@RequestParam(required = false) RequestStatus status,
                                            @RequestParam(required = false) Long clientId,
                                            @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size,
                                            @RequestParam(required = false) String sort) {
        return discounts.search(status, clientId, page, size, sort);
    }

    @GetMapping("/{id}")
    public DiscountDto get(@PathVariable Long id) {
        return discounts.get(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
    public DiscountDto approve(@PathVariable Long id, @Valid @RequestBody(required = false) DecisionRequest body) {
        return discounts.approve(id, body == null ? null : body.comment());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
    public DiscountDto reject(@PathVariable Long id, @Valid @RequestBody(required = false) DecisionRequest body) {
        return discounts.reject(id, body == null ? null : body.comment());
    }
}
