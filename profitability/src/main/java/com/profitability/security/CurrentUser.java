package com.profitability.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** Доступ к данным текущего пользователя из JWT (id, логин, роль). */
@Component
public class CurrentUser {

    private Jwt jwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt;
        }
        throw new AccessDeniedException("Требуется аутентификация");
    }

    public Long id() {
        Number uid = jwt().getClaim("uid");
        return uid.longValue();
    }

    public String login() {
        return jwt().getSubject();
    }

    /** Код роли: ADMIN, ANALYST или SALES. */
    public String role() {
        return jwt().getClaimAsString("role");
    }

    public boolean hasRole(String code) {
        return code.equals(role());
    }
}
