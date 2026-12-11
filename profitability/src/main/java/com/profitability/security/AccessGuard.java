package com.profitability.security;

import com.profitability.domain.Client;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Ограничение видимости: менеджер по продажам работает только со своими клиентами. */
@Component
@RequiredArgsConstructor
public class AccessGuard {

    private final CurrentUser current;

    /** id менеджера для фильтрации выборок или null, если ограничения нет (ADMIN, ANALYST). */
    public Long managerFilter() {
        return current.hasRole("SALES") ? current.id() : null;
    }

    public void checkClient(Client client) {
        Long mgr = managerFilter();
        if (mgr != null && !mgr.equals(client.getManager().getId())) {
            throw new AccessDeniedException("Клиент закреплён за другим менеджером");
        }
    }
}
