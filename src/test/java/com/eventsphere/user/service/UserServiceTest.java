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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private UserService userService;

    private RegisterRequest validRequest;
    private Role customerRole;

    @BeforeEach
    void setUp() {
        validRequest = new RegisterRequest(
                "Jane Doe",
                "Jane.Doe@Example.com",
                "SuperSecret123!",
                "+1234567890"
        );

        customerRole = new Role("CUSTOMER", "Regular platform customer");
        customerRole.setRoleId(1L);
    }

    @Test
    @DisplayName("Should successfully register user, encode password, and assign default CUSTOMER role")
    void register_successfulRegistration() {
        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.of(customerRole));
        when(passwordEncoder.encode("SuperSecret123!")).thenReturn("$2a$10$encodedSecureHashExample");

        User savedUserMock = new User(
                "Jane Doe",
                "jane.doe@example.com",
                "$2a$10$encodedSecureHashExample",
                "+1234567890"
        );
        savedUserMock.setUserId(101L);

        when(userRepository.save(any(User.class))).thenReturn(savedUserMock);

        UserProfileResponse response = userService.register(validRequest);

        assertNotNull(response);
        assertEquals(101L, response.getUserId());
        assertEquals("Jane Doe", response.getFullName());
        assertEquals("jane.doe@example.com", response.getEmail());
        assertEquals("+1234567890", response.getPhone());
        assertFalse(response.isEmailVerified());
        assertNotNull(response.getRoles());
        assertTrue(response.getRoles().contains("CUSTOMER"));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User persistedUser = userCaptor.getValue();

        assertEquals("Jane Doe", persistedUser.getFullName());
        assertEquals("jane.doe@example.com", persistedUser.getEmail());
        assertEquals("$2a$10$encodedSecureHashExample", persistedUser.getPasswordHash());
        assertFalse(persistedUser.getPasswordHash().contains("SuperSecret123!"));

        ArgumentCaptor<UserRole> userRoleCaptor = ArgumentCaptor.forClass(UserRole.class);
        verify(userRoleRepository).save(userRoleCaptor.capture());
        UserRole persistedUserRole = userRoleCaptor.getValue();

        assertEquals(savedUserMock, persistedUserRole.getUser());
        assertEquals(customerRole, persistedUserRole.getRole());
    }

    @Test
    @DisplayName("Should reject registration when email already exists without leaking email in exception message")
    void register_duplicateEmailRejection() {
        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(true);

        UserAlreadyExistsException exception = assertThrows(
                UserAlreadyExistsException.class,
                () -> userService.register(validRequest)
        );

        assertEquals("Email is already registered", exception.getMessage());
        assertFalse(exception.getMessage().contains("jane.doe@example.com"));

        verify(userRepository, never()).save(any(User.class));
        verify(userRoleRepository, never()).save(any(UserRole.class));
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    @DisplayName("Should encode password and never store plaintext password")
    void register_passwordIsEncodedAndNeverPlaintext() {
        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.of(customerRole));
        when(passwordEncoder.encode("SuperSecret123!")).thenReturn("$2a$10$hashedValue987");

        User savedUser = new User("Jane Doe", "jane.doe@example.com", "$2a$10$hashedValue987", "+1234567890");
        savedUser.setUserId(202L);
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        userService.register(validRequest);

        verify(passwordEncoder).encode("SuperSecret123!");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());

        User capturedUser = userCaptor.getValue();
        assertEquals("$2a$10$hashedValue987", capturedUser.getPasswordHash());
        assertFalse(capturedUser.getPasswordHash().contains("SuperSecret123!"));
    }

    @Test
    @DisplayName("Should fall back to ROLE_CUSTOMER if CUSTOMER role is not found")
    void register_fallbackRoleCustomer() {
        Role fallbackRole = new Role("ROLE_CUSTOMER", "Fallback customer role");
        fallbackRole.setRoleId(2L);

        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.empty());
        when(roleRepository.findByRoleName("ROLE_CUSTOMER")).thenReturn(Optional.of(fallbackRole));
        when(passwordEncoder.encode("SuperSecret123!")).thenReturn("encodedHash");

        User savedUser = new User("Jane Doe", "jane.doe@example.com", "encodedHash", null);
        savedUser.setUserId(303L);
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        UserProfileResponse response = userService.register(validRequest);

        assertNotNull(response);
        assertTrue(response.getRoles().contains("ROLE_CUSTOMER"));

        ArgumentCaptor<UserRole> captor = ArgumentCaptor.forClass(UserRole.class);
        verify(userRoleRepository).save(captor.capture());
        assertEquals("ROLE_CUSTOMER", captor.getValue().getRole().getRoleName());
    }

    @Test
    @DisplayName("Should fail when default customer role is missing from database")
    void register_missingDefaultRoleCausesFailure() {
        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.empty());
        when(roleRepository.findByRoleName("ROLE_CUSTOMER")).thenReturn(Optional.empty());

        ResourceNotFoundException exception = assertThrows(
                ResourceNotFoundException.class,
                () -> userService.register(validRequest)
        );

        assertEquals("Default customer role not found in database", exception.getMessage());
        verify(userRepository, never()).save(any(User.class));
        verify(userRoleRepository, never()).save(any(UserRole.class));
    }

    @Test
    @DisplayName("Should propagate exception if role assignment persistence fails so transaction rolls back")
    void register_roleAssignmentFailurePropagatesException() {
        when(userRepository.existsByEmail("jane.doe@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.of(customerRole));
        when(passwordEncoder.encode(any())).thenReturn("hashedPass");

        User savedUser = new User("Jane Doe", "jane.doe@example.com", "hashedPass", null);
        savedUser.setUserId(404L);
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        when(userRoleRepository.save(any(UserRole.class)))
                .thenThrow(new IllegalStateException("Simulated database failure on user_roles insert"));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> userService.register(validRequest)
        );

        assertEquals("Simulated database failure on user_roles insert", exception.getMessage());
    }

    @Test
    @DisplayName("Should verify register method is annotated with @Transactional to ensure atomic rollback")
    void register_annotatedWithTransactional() throws NoSuchMethodException {
        Method registerMethod = UserService.class.getMethod("register", RegisterRequest.class);
        assertTrue(registerMethod.isAnnotationPresent(Transactional.class),
                "UserService.register must be annotated with @Transactional for atomic rollbacks");
    }

    @Test
    @DisplayName("Should normalize email using Locale.ROOT and handle whitespace")
    void register_emailNormalizedWithLocaleRoot() {
        RegisterRequest request = new RegisterRequest(
                "User Name",
                "  USER.NAME@DOMAIN.COM  ",
                "Password123!",
                null
        );

        when(userRepository.existsByEmail("user.name@domain.com")).thenReturn(false);
        when(roleRepository.findByRoleName("CUSTOMER")).thenReturn(Optional.of(customerRole));
        when(passwordEncoder.encode(any())).thenReturn("hashedPass");

        User savedUser = new User("User Name", "user.name@domain.com", "hashedPass", null);
        savedUser.setUserId(505L);
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        UserProfileResponse response = userService.register(request);

        assertEquals("user.name@domain.com", response.getEmail());
        assertNull(response.getPhone());
    }

    @Test
    @DisplayName("becomeOrganizer adds ORGANIZER role while preserving existing CUSTOMER role")
    void becomeOrganizer_successfulActivation() {
        User user = new User("Alice", "alice@example.com", "hash", null);
        user.setUserId(10L);

        Role organizerRole = new Role("ORGANIZER", "Event organizer");
        organizerRole.setRoleId(2L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRoleRepository.existsByUser_UserIdAndRole_RoleName(10L, "ORGANIZER")).thenReturn(false);
        when(userRoleRepository.existsByUser_UserIdAndRole_RoleName(10L, "ROLE_ORGANIZER")).thenReturn(false);
        when(roleRepository.findByRoleName("ORGANIZER")).thenReturn(Optional.of(organizerRole));

        UserRole customerUr = new UserRole(user, customerRole);
        UserRole organizerUr = new UserRole(user, organizerRole);
        when(userRoleRepository.findByUser_UserId(10L)).thenReturn(java.util.List.of(customerUr, organizerUr));

        UserProfileResponse response = userService.becomeOrganizer(10L);

        assertNotNull(response);
        assertEquals(2, response.getRoles().size());
        assertTrue(response.getRoles().contains("CUSTOMER"), "Customer role must be preserved");
        assertTrue(response.getRoles().contains("ORGANIZER"), "Organizer role must be added");
        assertFalse(response.getRoles().contains("ADMIN"), "Admin role must never be granted");

        verify(userRoleRepository).saveAndFlush(any(UserRole.class));
    }

    @Test
    @DisplayName("becomeOrganizer is idempotent when user already has ORGANIZER role")
    void becomeOrganizer_idempotentWhenAlreadyOrganizer() {
        User user = new User("Alice", "alice@example.com", "hash", null);
        user.setUserId(10L);

        Role organizerRole = new Role("ORGANIZER", "Event organizer");
        organizerRole.setRoleId(2L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRoleRepository.existsByUser_UserIdAndRole_RoleName(10L, "ORGANIZER")).thenReturn(true);

        UserRole customerUr = new UserRole(user, customerRole);
        UserRole organizerUr = new UserRole(user, organizerRole);
        when(userRoleRepository.findByUser_UserId(10L)).thenReturn(java.util.List.of(customerUr, organizerUr));

        UserProfileResponse response = userService.becomeOrganizer(10L);

        assertNotNull(response);
        assertTrue(response.getRoles().contains("ORGANIZER"));
        verify(userRoleRepository, never()).saveAndFlush(any(UserRole.class));
    }

    @Test
    @DisplayName("becomeOrganizer recovers idempotently when concurrent request triggers PK constraint violation")
    void becomeOrganizer_concurrentInsertConflictRecoversIdempotently() {
        User user = new User("Alice", "alice@example.com", "hash", null);
        user.setUserId(10L);

        Role organizerRole = new Role("ORGANIZER", "Event organizer");
        organizerRole.setRoleId(2L);

        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRoleRepository.existsByUser_UserIdAndRole_RoleName(10L, "ORGANIZER"))
                .thenReturn(false)
                .thenReturn(true);
        when(userRoleRepository.existsByUser_UserIdAndRole_RoleName(10L, "ROLE_ORGANIZER")).thenReturn(false);
        when(roleRepository.findByRoleName("ORGANIZER")).thenReturn(Optional.of(organizerRole));
        when(userRoleRepository.saveAndFlush(any(UserRole.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint user_roles_pkey"));

        UserRole customerUr = new UserRole(user, customerRole);
        UserRole organizerUr = new UserRole(user, organizerRole);
        when(userRoleRepository.findByUser_UserId(10L)).thenReturn(java.util.List.of(customerUr, organizerUr));

        UserProfileResponse response = userService.becomeOrganizer(10L);

        assertNotNull(response);
        assertTrue(response.getRoles().contains("CUSTOMER"));
        assertTrue(response.getRoles().contains("ORGANIZER"));
        assertFalse(response.getRoles().contains("ADMIN"));
    }
}
