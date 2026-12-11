package com.profitability.web;

import com.profitability.security.CurrentUser;
import com.profitability.service.AuthService;
import com.profitability.web.dto.LoginRequest;
import com.profitability.web.dto.LoginResponse;
import com.profitability.web.dto.MeResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService auth;
    private final CurrentUser currentUser;

    /** Вход: возвращает JWT. Доступен без токена. */
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return auth.login(request);
    }

    /** Данные текущего пользователя по токену. */
    @GetMapping("/me")
    public MeResponse me() {
        return new MeResponse(currentUser.id(), currentUser.login(), currentUser.role());
    }
}
