package com.worktrail.api.security;

import com.worktrail.api.config.SecurityProperties;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.error.RateLimitException;
import com.worktrail.api.web.dto.PairingResponse;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairingServiceTest {

    private static final String SECRET =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-06T15:00:00Z"), ZoneOffset.UTC);

    private static PairingService service() {
        SecurityProperties properties = new SecurityProperties(SECRET, Duration.ofDays(7), "pair-me");
        return new PairingService(properties, new JwtService(properties), new PairingRateLimiter(CLOCK));
    }

    @Test
    void pairsWithCorrectCodeAndReturnsVerifiableToken() {
        PairingService service = service();

        PairingResponse response = service.pair("vault-a", "MacBook", "pair-me", "1.2.3.4");

        assertEquals("vault-a", response.vaultId());
        assertTrue(response.deviceId().matches("^dev_[0-9a-f]{32}$"));
        DevicePrincipal principal = new JwtService(
                new SecurityProperties(SECRET, Duration.ofDays(7), "pair-me")).parse(response.token());
        assertEquals(response.deviceId(), principal.deviceId());
        assertEquals("MacBook", principal.deviceName());
    }

    @Test
    void rejectsWrongPairingCode() {
        PairingService service = service();

        ApiException exception = assertThrows(ApiException.class,
                () -> service.pair("vault-a", "MacBook", "wrong", "1.2.3.4"));

        assertEquals("INVALID_PAIRING_CODE", exception.code());
    }

    @Test
    void rejectsBlankDeviceName() {
        PairingService service = service();

        ApiException exception = assertThrows(ApiException.class,
                () -> service.pair("vault-a", "  ", "pair-me", "1.2.3.4"));

        assertEquals("INVALID_DEVICE_NAME", exception.code());
    }

    @Test
    void rateLimitsRepeatedPairingAttempts() {
        PairingService service = service();

        for (int attempt = 0; attempt < PairingRateLimiter.MAX_ATTEMPTS; attempt++) {
            assertThrows(ApiException.class,
                    () -> service.pair("vault-a", "MacBook", "wrong", "9.9.9.9"));
        }

        ApiException exception = assertThrows(ApiException.class,
                () -> service.pair("vault-a", "MacBook", "pair-me", "9.9.9.9"));
        assertEquals("PAIRING_RATE_LIMITED", exception.code());
        assertTrue(exception instanceof RateLimitException);
        assertTrue(((RateLimitException) exception).retryAfterSeconds() > 0);
    }
}
