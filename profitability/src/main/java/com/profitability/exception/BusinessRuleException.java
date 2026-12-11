package com.profitability.exception;

/** Нарушено бизнес-правило (HTTP 409), например решение по заявке уже принято. */
public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) {
        super(message);
    }
}
