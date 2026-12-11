package com.profitability.web;

import com.profitability.domain.enums.OrderStatus;
import com.profitability.service.OrderService;
import com.profitability.web.dto.OrderDto;
import com.profitability.web.dto.OrderRequest;
import com.profitability.web.dto.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orders;

    /** Фильтры: клиент, статус, период (from/to, формат yyyy-MM-dd); sort=date,desc | status | client | id. */
    @GetMapping
    public PageResponse<OrderDto> search(@RequestParam(required = false) Long clientId,
                                         @RequestParam(required = false) OrderStatus status,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size,
                                         @RequestParam(required = false) String sort) {
        return orders.search(clientId, status, from, to, page, size, sort);
    }

    @GetMapping("/{id}")
    public OrderDto get(@PathVariable Long id) {
        return orders.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public OrderDto create(@Valid @RequestBody OrderRequest request) {
        return orders.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public OrderDto update(@PathVariable Long id, @Valid @RequestBody OrderRequest request) {
        return orders.update(id, request);
    }

    /** Отгрузка заказа: NEW → SHIPPED и создание платежа по условиям отсрочки клиента. */
    @PostMapping("/{id}/ship")
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public OrderDto ship(@PathVariable Long id) {
        return orders.ship(id);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN','SALES')")
    public OrderDto cancel(@PathVariable Long id) {
        return orders.cancel(id);
    }
}
