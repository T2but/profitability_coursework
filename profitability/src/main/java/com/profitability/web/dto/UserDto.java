package com.profitability.web.dto;

import java.time.Instant;

public record UserDto(Long id, String login, String fullName, String role, boolean active, Instant createdAt) {
}
