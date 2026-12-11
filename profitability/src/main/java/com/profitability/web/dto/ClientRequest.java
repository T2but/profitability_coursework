package com.profitability.web.dto;

import com.profitability.domain.enums.Segment;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * managerId: для роли SALES игнорируется (клиент закрепляется за самим менеджером),
 * для ADMIN обязателен при создании. active: null = не менять (при создании - true).
 */
public record ClientRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Pattern(regexp = "\\d{9}", message = "УНП должен состоять из 9 цифр") String unp,
        @NotNull Segment segment,
        @NotNull @Min(0) @Max(365) Integer paymentTermsDays,
        Long managerId,
        Boolean active) {
}
