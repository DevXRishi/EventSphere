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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    private final TransactionTemplate requiresNewTxTemplate;
    private final TransactionTemplate readOnlyTxTemplate;

    public UserService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       UserRoleRepository userRoleRepository,
                       PasswordEncoder passwordEncoder,
                       PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordEncoder = passwordEncoder;
        this.requiresNewTxTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnlyTxTemplate = new TransactionTemplate(transactionManager);
        this.readOnlyTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnlyTxTemplate.setReadOnly(true);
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

        return buildUserProfile(user);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UserProfileResponse becomeOrganizer(Long userId) {
        try {
            return requiresNewTxTemplate.execute(status -> activateOrganizerRole(userId));
        } catch (DataIntegrityViolationException ex) {
            return readOnlyTxTemplate.execute(status -> {
                if (hasOrganizerRole(userId)) {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
                    return buildUserProfile(user);
                }
                throw ex;
            });
        }
    }

    private UserProfileResponse activateOrganizerRole(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));

        if (!hasOrganizerRole(userId)) {
            Role organizerRole = roleRepository.findByRoleName("ORGANIZER")
                    .or(() -> roleRepository.findByRoleName("ROLE_ORGANIZER"))
                    .orElseThrow(() -> new ResourceNotFoundException("Organizer role not configured in database"));

            UserRole userRole = new UserRole(user, organizerRole);
            userRoleRepository.saveAndFlush(userRole);
        }

        return buildUserProfile(user);
    }

    private boolean hasOrganizerRole(Long userId) {
        return userRoleRepository.existsByUser_UserIdAndRole_RoleName(userId, "ORGANIZER")
                || userRoleRepository.existsByUser_UserIdAndRole_RoleName(userId, "ROLE_ORGANIZER");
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
