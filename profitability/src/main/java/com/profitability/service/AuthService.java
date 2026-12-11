package com.profitability.service;

import com.profitability.domain.User;
import com.profitability.repository.UserRepository;
import com.profitability.security.JwtService;
import com.profitability.web.dto.LoginRequest;
import com.profitability.web.dto.LoginResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String BAD_CREDENTIALS = "Неверный логин или пароль";

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        User user = users.findByLogin(request.login().trim())
                .orElseThrow(() -> new BadCredentialsException(BAD_CREDENTIALS));
        if (!user.isActive() || !encoder.matches(request.password(), user.getPasswordHash())) {
            throw new BadCredentialsException(BAD_CREDENTIALS);
        }
        return new LoginResponse(jwt.issue(user), "Bearer", jwt.ttlSeconds(), user.getId(),
                user.getLogin(), user.getFullName(), user.getRole().getCode().name());
    }
}
