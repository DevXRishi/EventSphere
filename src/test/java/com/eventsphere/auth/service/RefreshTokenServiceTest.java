package com.eventsphere.auth.service;

import com.eventsphere.auth.entity.RefreshToken;
import com.eventsphere.auth.repository.RefreshTokenRepository;
import com.eventsphere.common.exception.InvalidTokenException;
import com.eventsphere.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseCookie;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    private RefreshTokenService refreshTokenService;
    private User testUser;

    @BeforeEach
    void setUp() {
        refreshTokenService = new RefreshTokenService(refreshTokenRepository, 604800000L, "eventsphere_refresh_token", false, "Lax");

        testUser = new User("Test User", "test@example.com", "hash", null);
        testUser.setUserId(1L);
    }

    @Test
    @DisplayName("Should create refresh token and persist only SHA-256 hash")
    void createRefreshToken_persistsHashedToken() {
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RefreshTokenService.TokenResult result = refreshTokenService.createRefreshToken(testUser);

        assertNotNull(result.rawToken());
        assertNotNull(result.entity());
        assertNotEquals(result.rawToken(), result.entity().getTokenHash());
        assertEquals(64, result.entity().getTokenHash().length());
        assertTrue(result.entity().getExpiresAt().isAfter(Instant.now()));
        assertNull(result.entity().getRevokedAt());
    }

    @Test
    @DisplayName("Should rotate active token, revoke previous, and set replacement link")
    void rotateRefreshToken_validToken_rotatesSuccessfully() {
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RefreshTokenService.TokenResult initialResult = refreshTokenService.createRefreshToken(testUser);
        RefreshToken initialToken = initialResult.entity();

        when(refreshTokenRepository.findByTokenHashWithLock(initialToken.getTokenHash()))
                .thenReturn(Optional.of(initialToken));

        RefreshTokenService.RotationResult rotationResult = refreshTokenService.rotateRefreshToken(initialResult.rawToken());

        assertNotNull(rotationResult.newRawToken());
        assertNotEquals(initialResult.rawToken(), rotationResult.newRawToken());
        assertEquals(testUser, rotationResult.user());
        assertNotNull(initialToken.getRevokedAt());
        assertNotNull(initialToken.getReplacedBy());
    }

    @Test
    @DisplayName("Should detect token reuse and revoke all tokens in family")
    void rotateRefreshToken_revokedToken_triggersReuseDetection() {
        RefreshToken revokedToken = new RefreshToken(testUser, "revoked_hash", Instant.now().plusSeconds(3600));
        revokedToken.setRevokedAt(Instant.now().minusSeconds(60));

        RefreshToken activeSibling = new RefreshToken(testUser, "active_hash", Instant.now().plusSeconds(3600));

        when(refreshTokenRepository.findByTokenHashWithLock(any())).thenReturn(Optional.of(revokedToken));
        when(refreshTokenRepository.findByUser_UserId(testUser.getUserId())).thenReturn(List.of(revokedToken, activeSibling));

        assertThrows(InvalidTokenException.class, () -> refreshTokenService.rotateRefreshToken("any_raw_token"));

        assertNotNull(activeSibling.getRevokedAt(), "Active token in the same family must be revoked on reuse");
    }

    @Test
    @DisplayName("Should reject expired refresh token")
    void rotateRefreshToken_expiredToken_throwsInvalidTokenException() {
        RefreshToken expiredToken = new RefreshToken(testUser, "expired_hash", Instant.now().minusSeconds(3600));

        when(refreshTokenRepository.findByTokenHashWithLock(any())).thenReturn(Optional.of(expiredToken));

        assertThrows(InvalidTokenException.class, () -> refreshTokenService.rotateRefreshToken("expired_token"));
    }

    @Test
    @DisplayName("Should create cookie with HttpOnly, SameSite=Lax, and proper path")
    void createCookie_hasSecureAttributes() {
        ResponseCookie cookie = refreshTokenService.createCookie("test-token", true);

        assertEquals("eventsphere_refresh_token", cookie.getName());
        assertEquals("test-token", cookie.getValue());
        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.isSecure());
        assertEquals("/api/v1/auth", cookie.getPath());
        assertEquals("Lax", cookie.getSameSite());
        assertTrue(cookie.getMaxAge().getSeconds() > 0);
    }

    @Test
    @DisplayName("Clear cookie should expire immediately with Max-Age 0")
    void clearCookie_expiresImmediately() {
        ResponseCookie cookie = refreshTokenService.clearCookie(false);

        assertEquals("eventsphere_refresh_token", cookie.getName());
        assertEquals("", cookie.getValue());
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.isSecure());
        assertEquals(0, cookie.getMaxAge().getSeconds());
    }

    @Test
    @DisplayName("Should enforce Secure=true when production cookie.secure is configured")
    void createCookie_productionConfig_forcesSecure() {
        RefreshTokenService prodService = new RefreshTokenService(refreshTokenRepository, 604800000L, "eventsphere_refresh_token", true, "Strict");
        ResponseCookie cookie = prodService.createCookie("test-token", false);

        assertTrue(cookie.isSecure(), "Production cookie must always have Secure=true regardless of request");
        assertEquals("Strict", cookie.getSameSite());

        ResponseCookie clear = prodService.clearCookie(false);
        assertTrue(clear.isSecure(), "Production clear cookie must always have Secure=true");
        assertEquals("Strict", clear.getSameSite());
    }
}
