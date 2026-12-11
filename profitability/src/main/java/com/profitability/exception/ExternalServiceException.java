package com.profitability.exception;

/** Внешняя система (ERP) недоступна или вернула ошибку (HTTP 502). */
public class ExternalServiceException extends RuntimeException {
    public ExternalServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
