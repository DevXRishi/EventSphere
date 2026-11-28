package com.eventsphere.auth.service;

import com.eventsphere.auth.dto.AuthResponse;
import com.eventsphere.auth.dto.LoginRequest;
import com.eventsphere.auth.security.JwtService;
import com.eventsphere.common.exception.InvalidTokenException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.user.dto.UserProfileResponse;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public record AuthSessionResult(AuthResponse response, String rawRefreshToken) {}

    public AuthService(AuthenticationManager authenticationManager,
                       UserRepository userRepository,
                       UserRoleRepository userRoleRepository,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService) {
        this.authenticationManager = authenticationManager;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public AuthSessionResult login(LoginRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);

        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizedEmail, request.getPassword())
        );

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        List<String> authorityStrings = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();

        String accessToken = jwtService.generateAccessToken(user.getUserId(), user.getEmail(), authorityStrings);
        RefreshTokenService.TokenResult tokenResult = refreshTokenService.createRefreshToken(user);

        UserProfileResponse profile = buildUserProfile(user);
        AuthResponse authResponse = new AuthResponse(
                accessToken,
                jwtService.getAccessTokenExpirationMs(),
                profile
        );

        return new AuthSessionResult(authResponse, tokenResult.rawToken());
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthSessionResult refresh(String rawRefreshToken) {
        RefreshTokenService.RotationResult rotationResult = refreshTokenService.rotateRefreshToken(rawRefreshToken);
        User user = rotationResult.user();

        List<UserRole> userRoles = userRoleRepository.findByUser_UserId(user.getUserId());
        List<String> authorityStrings = userRoles.stream()
                .map(ur -> {
                    String roleName = ur.getRole().getRoleName();
                    return roleName.startsWith("ROLE_") ? roleName : "ROLE_" + roleName;
                })
                .toList();

        String accessToken = jwtService.generateAccessToken(user.getUserId(), user.getEmail(), authorityStrings);
        UserProfileResponse profile = buildUserProfile(user);
        AuthResponse authResponse = new AuthResponse(
                accessToken,
                jwtService.getAccessTokenExpirationMs(),
                profile
        );

        return new AuthSessionResult(authResponse, rotationResult.newRawToken());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.revokeToken(rawRefreshToken);
    }

    private UserProfileResponse buildUserProfile(User user) {
        List<UserRole> userRoles = userRoleRepository.findByUser_UserId(user.getUserId());
        Set<String> roleNames = userRoles.stream()
                .map(ur -> ur.getRole().getRoleName())
                .collect(Collectors.toSet());

        return new UserProfileResponse(
                user.getUserId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getEmailVerifiedAt() != null,
                user.getCreatedAt(),
                roleNames
        );
    }
}
