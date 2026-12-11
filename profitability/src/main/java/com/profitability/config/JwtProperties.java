package com.profitability.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Настройки JWT из application.properties (префикс app.jwt). */
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, long ttlMinutes) {
}
