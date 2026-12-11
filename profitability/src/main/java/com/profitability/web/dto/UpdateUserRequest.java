package com.profitability.web.dto;

import com.profitability.domain.enums.RoleCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** newPassword необязателен: если задан, пароль пользователя меняется. */
public record UpdateUserRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotNull RoleCode role,
        @NotNull Boolean active,
        @Size(min = 8, max = 72) String newPassword) {
}
