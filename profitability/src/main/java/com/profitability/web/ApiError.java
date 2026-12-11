package com.profitability.web;

import java.time.OffsetDateTime;
import java.util.Map;

/** Единый формат ошибки REST API. */
public record ApiError(
        OffsetDateTime timestamp,
        int status,
        String error,
        String message,
        String path,
        Map<String, String> fieldErrors) {
}
