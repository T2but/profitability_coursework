package com.profitability.exception;

/** Запрошенная запись не найдена (HTTP 404). */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
