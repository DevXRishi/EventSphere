package com.eventsphere.user.service;

import com.eventsphere.auth.dto.RegisterRequest;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.common.exception.UserAlreadyExistsException;
import com.eventsphere.user.dto.UserProfileResponse;
import com.eventsphere.user.entity.Role;
import com.eventsphere.user.entity.User;
import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.repository.RoleRepository;
import com.eventsphere.user.repository.UserRepository;
import com.eventsphere.user.repository.UserRoleRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class UserService {

    private static final String DEFAULT_ROLE_NAME = "CUSTOMER";
    private static final String FALLBACK_ROLE_NAME = "ROLE_CUSTOMER";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       UserRoleRepository userRoleRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserProfileResponse register(RegisterRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new UserAlreadyExistsException("Email is already registered");
        }

        Role defaultRole = roleRepository.findByRoleName(DEFAULT_ROLE_NAME)
                .or(() -> roleRepository.findByRoleName(FALLBACK_ROLE_NAME))
                .orElseThrow(() -> new ResourceNotFoundException("Default customer role not found in database"));

        String rawPhone = request.getPhone() != null && !request.getPhone().isBlank()
                ? request.getPhone().trim()
                : null;

        String encodedPassword = passwordEncoder.encode(request.getPassword());

        User user = new User(
                request.getFullName().trim(),
                normalizedEmail,
                encodedPassword,
                rawPhone
        );

        User savedUser = userRepository.save(user);

        UserRole userRole = new UserRole(savedUser, defaultRole);
        userRoleRepository.save(userRole);

        return new UserProfileResponse(
                savedUser.getUserId(),
                savedUser.getFullName(),
                savedUser.getEmail(),
                savedUser.getPhone(),
                savedUser.getEmailVerifiedAt() != null,
                savedUser.getCreatedAt(),
                Set.of(defaultRole.getRoleName())
        );
    }

    public UserProfileResponse getProfileByEmail(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));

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
