package com.profitability.security;

import com.profitability.config.JwtProperties;
import com.profitability.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Выпуск JWT для пользователя. Проверка токена выполняется Spring Security. */
@Service
@RequiredArgsConstructor
public class JwtService {

    private final JwtEncoder encoder;
    private final JwtProperties props;

    public long ttlSeconds() {
        return props.ttlMinutes() * 60;
    }

    public String issue(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("profitability")
                .issuedAt(now)
                .expiresAt(now.plus(props.ttlMinutes(), ChronoUnit.MINUTES))
                .subject(user.getLogin())
                .claim("uid", user.getId())
                .claim("role", user.getRole().getCode().name())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
