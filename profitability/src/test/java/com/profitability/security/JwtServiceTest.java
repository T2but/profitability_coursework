package com.profitability.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.profitability.config.JwtProperties;
import com.profitability.domain.Role;
import com.profitability.domain.User;
import com.profitability.domain.enums.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JwtService: выпуск и проверка токена")
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-at-least-32-bytes-long!!";

    private static SecretKey key(String secret) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    private static JwtDecoder decoder(String secret) {
        return NimbusJwtDecoder.withSecretKey(key(secret)).macAlgorithm(MacAlgorithm.HS256).build();
    }

    private static JwtService service(long ttlMinutes) {
        return new JwtService(new NimbusJwtEncoder(new ImmutableSecret<>(key(SECRET))),
                new JwtProperties(SECRET, ttlMinutes));
    }

    private User analyst;

    @BeforeEach
    void setUp() {
        Role role = new Role();
        role.setCode(RoleCode.ANALYST);
        analyst = new User();
        analyst.setId(42L);
        analyst.setLogin("analyst");
        analyst.setRole(role);
    }

    @Test
    @DisplayName("токен содержит логин, идентификатор и роль пользователя")
    void claims() {
        Jwt jwt = decoder(SECRET).decode(service(60).issue(analyst));
        assertThat(jwt.getSubject()).isEqualTo("analyst");
        assertThat(((Number) jwt.getClaim("uid")).longValue()).isEqualTo(42L);
        assertThat(jwt.getClaimAsString("role")).isEqualTo("ANALYST");
    }

    @Test
    @DisplayName("срок жизни соответствует настройке app.jwt.ttl-minutes")
    void ttl() {
        JwtService svc = service(60);
        assertThat(svc.ttlSeconds()).isEqualTo(3600);
        Jwt jwt = decoder(SECRET).decode(svc.issue(analyst));
        assertThat(jwt.getExpiresAt()).isAfter(Instant.now().plusSeconds(3500));
        assertThat(jwt.getExpiresAt()).isBefore(Instant.now().plusSeconds(3700));
    }

    @Test
    @DisplayName("токен, подписанный другим ключом, не принимается")
    void wrongKeyRejected() {
        String token = service(60).issue(analyst);
        assertThatThrownBy(() -> decoder("another-secret-key-with-32-bytes-or-more!!").decode(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("просроченный токен не принимается")
    void expiredRejected() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().subject("analyst")
                .issuedAt(now.minusSeconds(7200)).expiresAt(now.minusSeconds(3600)).build();
        String token = new NimbusJwtEncoder(new ImmutableSecret<>(key(SECRET)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        assertThatThrownBy(() -> decoder(SECRET).decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("искажённый токен не принимается")
    void garbageRejected() {
        assertThatThrownBy(() -> decoder(SECRET).decode("not.a.jwt")).isInstanceOf(JwtException.class);
    }
}
