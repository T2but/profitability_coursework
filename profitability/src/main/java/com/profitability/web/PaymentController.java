package com.profitability.web;

import com.profitability.service.PaymentService;
import com.profitability.web.dto.PageResponse;
import com.profitability.web.dto.PayRequest;
import com.profitability.web.dto.PaymentDto;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService payments;

    /** status = PAID | UNPAID | OVERDUE; sort=dueDate,asc | paidDate | amount | id. */
    @GetMapping
    public PageResponse<PaymentDto> search(@RequestParam(required = false) Long orderId,
                                           @RequestParam(required = false) Long clientId,
                                           @RequestParam(required = false) String status,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size,
                                           @RequestParam(required = false) String sort) {
        return payments.search(orderId, clientId, status, page, size, sort);
    }

    /** Регистрация поступления платежа (тело необязательно: без paidDate берётся сегодняшняя дата). */
    @PostMapping("/{id}/pay")
    @PreAuthorize("hasAnyRole('ADMIN','ANALYST')")
    public PaymentDto pay(@PathVariable Long id, @RequestBody(required = false) PayRequest request) {
        return payments.pay(id, request == null ? null : request.paidDate());
    }
}
