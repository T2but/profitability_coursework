package com.profitability.web.dto;

import java.time.Instant;

public record ClientDto(Long id, String name, String unp, String segment, int paymentTermsDays,
                        Long managerId, String managerName, boolean active, Instant createdAt) {
}
