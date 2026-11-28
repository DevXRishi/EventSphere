package com.eventsphere.auth.controller;

import com.eventsphere.auth.dto.AuthResponse;
import com.eventsphere.auth.dto.LoginRequest;
import com.eventsphere.auth.dto.RegisterRequest;
import com.eventsphere.auth.security.LoginRateLimiter;
import com.eventsphere.auth.service.AuthService;
import com.eventsphere.auth.service.RefreshTokenService;
import com.eventsphere.common.exception.InvalidTokenException;
import com.eventsphere.user.dto.UserProfileResponse;
import com.eventsphere.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserService userService;
    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final LoginRateLimiter loginRateLimiter;
    private final CsrfTokenRepository csrfTokenRepository;

    public AuthController(UserService userService,
                          AuthService authService,
                          RefreshTokenService refreshTokenService,
                          LoginRateLimiter loginRateLimiter,
                          CsrfTokenRepository csrfTokenRepository) {
        this.userService = userService;
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
        this.loginRateLimiter = loginRateLimiter;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<UserProfileResponse> register(@Valid @RequestBody RegisterRequest request) {
        UserProfileResponse response = userService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String clientIp = extractClientIp(httpRequest);
        loginRateLimiter.checkRateLimit(clientIp);

        AuthService.AuthSessionResult session;
        try {
            session = authService.login(request);
            loginRateLimiter.recordSuccess(clientIp);
        } catch (BadCredentialsException e) {
            loginRateLimiter.recordFailure(clientIp);
            throw e;
        }

        CsrfToken csrfToken = csrfTokenRepository.generateToken(httpRequest);
        csrfTokenRepository.saveToken(csrfToken, httpRequest, httpResponse);

        boolean secure = httpRequest.isSecure();
        ResponseCookie cookie = refreshTokenService.createCookie(session.rawRefreshToken(), secure);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(session.response());
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(name = "${eventsphere.jwt.refresh-token-cookie-name:eventsphere_refresh_token}", required = false) String refreshToken,
            HttpServletRequest httpRequest) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new InvalidTokenException("Refresh token cookie is missing");
        }
        AuthService.AuthSessionResult session = authService.refresh(refreshToken);
        boolean secure = httpRequest.isSecure();
        ResponseCookie cookie = refreshTokenService.createCookie(session.rawRefreshToken(), secure);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(session.response());
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(
            @CookieValue(name = "${eventsphere.jwt.refresh-token-cookie-name:eventsphere_refresh_token}", required = false) String refreshToken,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            authService.logout(refreshToken);
        }
        csrfTokenRepository.saveToken(null, httpRequest, httpResponse);
        boolean secure = httpRequest.isSecure();
        ResponseCookie cookie = refreshTokenService.clearCookie(secure);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(Map.of("message", "Logged out successfully"));
    }

    private String extractClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
