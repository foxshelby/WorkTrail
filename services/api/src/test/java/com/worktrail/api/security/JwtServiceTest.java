package com.worktrail.api.security;

import com.worktrail.api.config.SecurityProperties;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String SECRET =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    private static SecurityProperties properties(String secret, Duration ttl) {
        return new SecurityProperties(secret, ttl, "pair-me");
    }

    @Test
    void issuesAndParsesToken() {
        JwtService jwt = new JwtService(properties(SECRET, Duration.ofHours(1)));
        JwtService.IssuedToken issued = jwt.issue("vault-a", "dev_" + "a".repeat(32), "张启明");

        DevicePrincipal principal = jwt.parse(issued.token());

        assertEquals("vault-a", principal.vaultId());
        assertEquals("dev_" + "a".repeat(32), principal.deviceId());
        assertEquals("张启明", principal.deviceName());
        assertTrue(issued.expiresAt().isAfter(java.time.Instant.now()));
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwt = new JwtService(properties(SECRET, Duration.ofHours(1)));
        String token = jwt.issue("vault-a", "dev_" + "a".repeat(32), "device").token();
        String tampered = token.substring(0, token.length() - 4)
                + (token.endsWith("aaaa") ? "bbbb" : "aaaa");

        assertThrows(JwtException.class, () -> jwt.parse(tampered));
    }

    @Test
    void rejectsExpiredToken() {
        JwtService jwt = new JwtService(properties(SECRET, Duration.ofMinutes(-2)));
        String token = jwt.issue("vault-a", "dev_" + "a".repeat(32), "device").token();

        assertThrows(JwtException.class, () -> jwt.parse(token));
    }

    @Test
    void rejectsShortSecret() {
        String shortSecret = Base64.getEncoder().encodeToString("too-short".getBytes());
        assertThrows(IllegalStateException.class,
                () -> new JwtService(properties(shortSecret, Duration.ofHours(1))));
    }

    @Test
    void rejectsInvalidBase64Secret() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(properties("!!!not-base64!!!", Duration.ofHours(1))));
    }

    @Test
    void tokensAreUnique() {
        JwtService jwt = new JwtService(properties(SECRET, Duration.ofHours(1)));
        String first = jwt.issue("vault-a", "dev_" + "a".repeat(32), "device").token();
        String second = jwt.issue("vault-a", "dev_" + "a".repeat(32), "device").token();

        assertNotEquals(first, second);
    }
}
