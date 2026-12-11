package com.profitability.web.dto;

public record LoginResponse(String token, String tokenType, long expiresInSeconds,
                            Long userId, String login, String fullName, String role) {
}
