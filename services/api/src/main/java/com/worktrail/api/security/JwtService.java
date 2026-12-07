package com.worktrail.api.security;

import com.worktrail.api.config.SecurityProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey key;
    private final Duration tokenTtl;

    public JwtService(SecurityProperties properties) {
        byte[] secret;
        try {
            secret = Decoders.BASE64.decode(properties.jwtSecret());
        } catch (RuntimeException exception) {
            throw new IllegalStateException("worktrail.security.jwt-secret must be valid Base64", exception);
        }
        if (secret.length < 32) {
            throw new IllegalStateException("worktrail.security.jwt-secret must decode to at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secret);
        this.tokenTtl = properties.tokenTtl();
    }

    public IssuedToken issue(String vaultId, String deviceId, String deviceName) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(tokenTtl);
        String token = Jwts.builder()
                .subject(deviceId)
                .claim("vault_id", vaultId)
                .claim("device_name", deviceName)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .id(UUID.randomUUID().toString())
                .signWith(key)
                .compact();
        return new IssuedToken(token, expiresAt);
    }

    public DevicePrincipal parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .clockSkewSeconds(30)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            String vaultId = claims.get("vault_id", String.class);
            String deviceName = claims.get("device_name", String.class);
            String deviceId = claims.getSubject();
            if (vaultId == null || deviceId == null) {
                throw new JwtException("token is missing required claims");
            }
            return new DevicePrincipal(vaultId, deviceId, deviceName == null ? "" : deviceName);
        } catch (JwtException | IllegalArgumentException exception) {
            throw new JwtException("invalid or expired token", exception);
        }
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }
}
