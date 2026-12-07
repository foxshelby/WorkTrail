package com.worktrail.api.security;

import com.worktrail.api.config.SecurityProperties;
import com.worktrail.api.domain.VaultIds;
import com.worktrail.api.error.ApiException;
import com.worktrail.api.web.dto.PairingResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

@Service
public class PairingService {

    private static final Logger log = LoggerFactory.getLogger(PairingService.class);

    private final SecurityProperties properties;
    private final JwtService jwtService;
    private final PairingRateLimiter rateLimiter;

    public PairingService(
            SecurityProperties properties,
            JwtService jwtService,
            PairingRateLimiter rateLimiter) {
        this.properties = properties;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
    }

    public PairingResponse pair(String vaultId, String deviceName, String pairingCode, String clientKey) {
        VaultIds.requireValid(vaultId);
        String name = deviceName == null ? "" : deviceName.trim();
        if (name.isEmpty()) {
            throw ApiException.badRequest("INVALID_DEVICE_NAME", "deviceName must not be blank");
        }

        if (!rateLimiter.tryAcquire(clientKey)) {
            throw ApiException.tooManyRequests(
                    "PAIRING_RATE_LIMITED",
                    "too many pairing attempts, try again later",
                    rateLimiter.retryAfterSeconds(clientKey));
        }
        if (!constantTimeEquals(properties.pairingCode(), pairingCode)) {
            throw ApiException.unauthorized("INVALID_PAIRING_CODE", "invalid pairing code");
        }

        String deviceId = "dev_" + UUID.randomUUID().toString().replace("-", "");
        JwtService.IssuedToken issued = jwtService.issue(vaultId, deviceId, name);
        log.info("paired device {} for vault {}", deviceId, vaultId);
        return new PairingResponse(vaultId, deviceId, issued.token(), issued.expiresAt());
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = actual == null ? new byte[0] : actual.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, actualBytes);
    }
}
