package com.eventsphere.auth.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String TEST_SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(TEST_SECRET, 900000L);
        jwtService.init();
    }

    @Test
    @DisplayName("Should generate valid token and extract subject, userId, and roles accurately")
    void generateAccessToken_andExtractClaims() {
        String token = jwtService.generateAccessToken(42L, "alex@example.com", List.of("ROLE_CUSTOMER"));

        assertNotNull(token);
        assertTrue(jwtService.validateToken(token));
        assertEquals("alex@example.com", jwtService.extractEmail(token));
        assertEquals(42L, jwtService.extractUserId(token));

        List<String> roles = jwtService.extractRoles(token);
        assertEquals(1, roles.size());
        assertEquals("ROLE_CUSTOMER", roles.get(0));
    }

    @Test
    @DisplayName("Should reject expired token")
    void validateToken_expiredToken_returnsFalse() {
        JwtService shortLivedService = new JwtService(TEST_SECRET, -1000L);
        shortLivedService.init();

        String expiredToken = shortLivedService.generateAccessToken(1L, "expired@example.com", List.of("ROLE_CUSTOMER"));
        assertFalse(jwtService.validateToken(expiredToken));
    }

    @Test
    @DisplayName("Should reject token signed with different key")
    void validateToken_differentKey_returnsFalse() {
        String otherSecret = "different_secret_key_that_is_at_least_32_bytes_long_123456";
        JwtService otherService = new JwtService(otherSecret, 900000L);
        otherService.init();

        String token = otherService.generateAccessToken(1L, "user@example.com", List.of("ROLE_CUSTOMER"));
        assertFalse(jwtService.validateToken(token));
    }

    @Test
    @DisplayName("Should reject malformed token strings")
    void validateToken_malformedToken_returnsFalse() {
        assertFalse(jwtService.validateToken("not.a.valid.jwt.token"));
        assertFalse(jwtService.validateToken(""));
        assertFalse(jwtService.validateToken(null));
    }

    @Test
    @DisplayName("Startup validation must fail if secret key is under 256 bits")
    void init_shortSecret_throwsIllegalStateException() {
        JwtService insecureService = new JwtService("too-short-secret", 900000L);
        assertThrows(IllegalStateException.class, insecureService::init);
    }
}
