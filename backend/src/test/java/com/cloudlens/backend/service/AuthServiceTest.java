package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.AuthResponse;
import com.cloudlens.backend.dto.GoogleAuthRequest;
import com.cloudlens.backend.dto.LoginRequest;
import com.cloudlens.backend.dto.SignupRequest;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.exception.AccountConflictException;
import com.cloudlens.backend.exception.BadCredentialsException;
import com.cloudlens.backend.exception.EmailAlreadyExistsException;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.JwtService;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String EXPECTED_GENERIC_ERROR = "Invalid email or password.";

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private GoogleTokenVerifierService googleTokenVerifierService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, jwtService, googleTokenVerifierService);
    }

    @Test
    void testSignupSuccess() {
        SignupRequest request = new SignupRequest("Alice", "Alice@Example.com", "password123", Role.PARTNER);

        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("hashedPassword123");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(1L);
            return u;
        });
        when(jwtService.generateToken(any(User.class))).thenReturn("mock-jwt-token");

        AuthResponse response = authService.signup(request);

        assertNotNull(response);
        assertEquals("mock-jwt-token", response.getToken());
        assertEquals("alice@example.com", response.getEmail());
        assertEquals(Role.PARTNER, response.getRole());
        assertEquals(AuthProvider.LOCAL, response.getAuthProvider());
        verify(passwordEncoder).encode("password123");
        verify(userRepository).save(any(User.class));
    }

    @Test
    void testSignupDuplicateEmailThrowsException() {
        SignupRequest request = new SignupRequest("Alice", "alice@example.com", "password123", Role.PARTNER);
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThrows(EmailAlreadyExistsException.class, () -> authService.signup(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void testLoginSuccess() {
        LoginRequest request = new LoginRequest("bob@example.com", "secret123");
        User user = new User(2L, "Bob", "bob@example.com", "hashedSecret", Role.CUSTOMER, AuthProvider.LOCAL);

        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret123", "hashedSecret")).thenReturn(true);
        when(jwtService.generateToken(user)).thenReturn("bob-jwt-token");

        AuthResponse response = authService.login(request);

        assertNotNull(response);
        assertEquals("bob-jwt-token", response.getToken());
        assertEquals("bob@example.com", response.getEmail());
        assertEquals(Role.CUSTOMER, response.getRole());
    }

    @Test
    void testLoginUnknownEmailThrowsGenericBadCredentials() {
        LoginRequest request = new LoginRequest("unknown@example.com", "secret123");
        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () -> authService.login(request));
        assertEquals(EXPECTED_GENERIC_ERROR, ex.getMessage());
    }

    @Test
    void testLoginPasswordMismatchThrowsGenericBadCredentials() {
        LoginRequest request = new LoginRequest("bob@example.com", "wrongpassword");
        User user = new User(2L, "Bob", "bob@example.com", "hashedSecret", Role.CUSTOMER, AuthProvider.LOCAL);

        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongpassword", "hashedSecret")).thenReturn(false);

        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () -> authService.login(request));
        assertEquals(EXPECTED_GENERIC_ERROR, ex.getMessage());
    }

    @Test
    void testLoginGoogleOnlyAccountThrowsGenericBadCredentials() {
        LoginRequest request = new LoginRequest("googleuser@example.com", "somepassword");
        User user = new User(3L, "Google User", "googleuser@example.com", null, Role.CUSTOMER, AuthProvider.GOOGLE);

        when(userRepository.findByEmail("googleuser@example.com")).thenReturn(Optional.of(user));

        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () -> authService.login(request));
        assertEquals(EXPECTED_GENERIC_ERROR, ex.getMessage());
    }

    @Test
    void testLoginAccountWithNullPasswordHashThrowsGenericBadCredentials() {
        LoginRequest request = new LoginRequest("legacy@example.com", "somepassword");
        User user = new User(30L, "Legacy User", "legacy@example.com", null, Role.CUSTOMER, AuthProvider.LOCAL);

        when(userRepository.findByEmail("legacy@example.com")).thenReturn(Optional.of(user));

        BadCredentialsException ex = assertThrows(BadCredentialsException.class, () -> authService.login(request));
        assertEquals(EXPECTED_GENERIC_ERROR, ex.getMessage());
    }

    @Test
    void testGoogleLoginExistingAccountPreservesRole() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", Role.CUSTOMER);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("existing@google.com");
        payload.set("name", "Existing User");

        User existingUser = new User(4L, "Existing User", "existing@google.com", null, Role.PARTNER, AuthProvider.GOOGLE);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("existing@google.com")).thenReturn(Optional.of(existingUser));
        when(jwtService.generateToken(existingUser)).thenReturn("existing-jwt");

        AuthResponse response = authService.googleLogin(request);

        assertNotNull(response);
        assertEquals(Role.PARTNER, response.getRole()); // Role preserved
        assertEquals("existing-jwt", response.getToken());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void testGoogleLoginLocalAccountRejectsLinking() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", Role.CUSTOMER);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("local@example.com");
        payload.set("name", "Local User");

        User localUser = new User(5L, "Local User", "local@example.com", "hash", Role.CUSTOMER, AuthProvider.LOCAL);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("local@example.com")).thenReturn(Optional.of(localUser));

        assertThrows(AccountConflictException.class, () -> authService.googleLogin(request));
    }

    @Test
    void testGoogleLoginNullProviderAccountRejectsLinking() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", Role.CUSTOMER);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("legacy@example.com");
        payload.set("name", "Legacy User");

        User legacyUser = new User(50L, "Legacy User", "legacy@example.com", null, Role.CUSTOMER, null);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("legacy@example.com")).thenReturn(Optional.of(legacyUser));

        assertThrows(AccountConflictException.class, () -> authService.googleLogin(request));
    }

    @Test
    void testGoogleLoginNewAccountSuccess() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", Role.PARTNER);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("newuser@gmail.com");
        payload.set("name", "New User");

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("newuser@gmail.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(6L);
            return u;
        });
        when(jwtService.generateToken(any(User.class))).thenReturn("new-jwt");

        AuthResponse response = authService.googleLogin(request);

        assertNotNull(response);
        assertEquals(6L, response.getUserId());
        assertEquals("newuser@gmail.com", response.getEmail());
        assertEquals(Role.PARTNER, response.getRole());
        assertEquals(AuthProvider.GOOGLE, response.getAuthProvider());
        verify(userRepository).save(any(User.class));
    }

    @Test
    void testGoogleLoginNewAccountWithoutValidRoleThrowsException() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", null);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("newuser@gmail.com");
        payload.set("name", "New User");

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("newuser@gmail.com")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> authService.googleLogin(request));
        verify(userRepository, never()).save(any(User.class));
    }
}
