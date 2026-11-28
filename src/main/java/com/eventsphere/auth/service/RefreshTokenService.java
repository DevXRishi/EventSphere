package com.eventsphere.auth.service;

import com.eventsphere.auth.entity.RefreshToken;
import com.eventsphere.auth.repository.RefreshTokenRepository;
import com.eventsphere.common.exception.InvalidTokenException;
import com.eventsphere.user.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final long refreshTokenExpirationMs;
    private final String cookieName;
    private final boolean defaultCookieSecure;
    private final String cookieSameSite;
    private final SecureRandom secureRandom = new SecureRandom();

    public record TokenResult(String rawToken, RefreshToken entity) {}
    public record RotationResult(String newRawToken, User user) {}

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            @Value("${eventsphere.jwt.refresh-token-expiration-ms:604800000}") long refreshTokenExpirationMs,
            @Value("${eventsphere.jwt.refresh-token-cookie-name:eventsphere_refresh_token}") String cookieName,
            @Value("${eventsphere.cookie.secure:false}") boolean defaultCookieSecure,
            @Value("${eventsphere.cookie.same-site:Lax}") String cookieSameSite) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
        this.cookieName = cookieName;
        this.defaultCookieSecure = defaultCookieSecure;
        this.cookieSameSite = cookieSameSite;
    }

    @Transactional
    public TokenResult createRefreshToken(User user) {
        String rawToken = generateSecureToken();
        String hash = hashToken(rawToken);
        Instant expiresAt = Instant.now().plusMillis(refreshTokenExpirationMs);

        RefreshToken entity = new RefreshToken(user, hash, expiresAt);
        RefreshToken saved = refreshTokenRepository.save(entity);

        return new TokenResult(rawToken, saved);
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public RotationResult rotateRefreshToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidTokenException("Refresh token is missing");
        }

        String hash = hashToken(rawRefreshToken);
        RefreshToken token = refreshTokenRepository.findByTokenHashWithLock(hash)
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        if (token.getRevokedAt() != null) {
            revokeUserTokenFamily(token.getUser().getUserId());
            throw new InvalidTokenException("Refresh token has already been revoked. Potential token reuse detected.");
        }

        if (token.getExpiresAt().isBefore(Instant.now())) {
            throw new InvalidTokenException("Refresh token has expired");
        }

        User user = token.getUser();
        String newRawToken = generateSecureToken();
        String newHash = hashToken(newRawToken);
        Instant newExpiresAt = Instant.now().plusMillis(refreshTokenExpirationMs);

        RefreshToken newToken = new RefreshToken(user, newHash, newExpiresAt);
        RefreshToken savedNewToken = refreshTokenRepository.save(newToken);

        token.setRevokedAt(Instant.now());
        token.setReplacedBy(savedNewToken);
        refreshTokenRepository.save(token);

        return new RotationResult(newRawToken, user);
    }

    @Transactional
    public void revokeToken(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        String hash = hashToken(rawRefreshToken);
        refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
            if (token.getRevokedAt() == null) {
                token.setRevokedAt(Instant.now());
                refreshTokenRepository.save(token);
            }
        });
    }

    public ResponseCookie createCookie(String rawRefreshToken, boolean requestIsSecure) {
        boolean effectiveSecure = defaultCookieSecure || requestIsSecure;
        return ResponseCookie.from(cookieName, rawRefreshToken)
                .httpOnly(true)
                .secure(effectiveSecure)
                .path("/api/v1/auth")
                .maxAge(refreshTokenExpirationMs / 1000)
                .sameSite(cookieSameSite)
                .build();
    }

    public ResponseCookie clearCookie(boolean requestIsSecure) {
        boolean effectiveSecure = defaultCookieSecure || requestIsSecure;
        return ResponseCookie.from(cookieName, "")
                .httpOnly(true)
                .secure(effectiveSecure)
                .path("/api/v1/auth")
                .maxAge(0)
                .sameSite(cookieSameSite)
                .build();
    }

    public String getCookieName() {
        return cookieName;
    }

    @Transactional
    public void revokeUserTokenFamily(Long userId) {
        List<RefreshToken> userTokens = refreshTokenRepository.findByUser_UserId(userId);
        Instant now = Instant.now();
        for (RefreshToken t : userTokens) {
            if (t.getRevokedAt() == null) {
                t.setRevokedAt(now);
            }
        }
        refreshTokenRepository.saveAllAndFlush(userTokens);
    }

    private String generateSecureToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encodedHash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(encodedHash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available in JVM", e);
        }
    }
}
