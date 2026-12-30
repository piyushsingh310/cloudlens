package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.AuthResponse;
import com.cloudlens.backend.dto.GoogleAuthRequest;
import com.cloudlens.backend.dto.LoginRequest;
import com.cloudlens.backend.dto.SignupRequest;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.exception.BadCredentialsException;
import com.cloudlens.backend.exception.EmailAlreadyExistsException;
import com.cloudlens.backend.exception.EmailVerificationRequiredException;
import com.cloudlens.backend.exception.InvalidGoogleTokenException;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.JwtService;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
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

    @Mock
    private EmailOtpService emailOtpService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                userRepository,
                passwordEncoder,
                jwtService,
                googleTokenVerifierService,
                emailOtpService
        );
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
        verify(emailOtpService).consumeVerifiedSignup("alice@example.com");
        verify(passwordEncoder).encode("password123");
        verify(userRepository).save(any(User.class));
    }

    @Test
    void testSignupWithoutOtpVerificationThrowsException() {
        SignupRequest request = new SignupRequest("Alice", "alice@example.com", "password123", Role.PARTNER);
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        doThrow(new EmailVerificationRequiredException("Email verification is required before creating an account."))
                .when(emailOtpService).consumeVerifiedSignup("alice@example.com");

        assertThrows(EmailVerificationRequiredException.class, () -> authService.signup(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void testSignupDuplicateEmailThrowsException() {
        SignupRequest request = new SignupRequest("Alice", "alice@example.com", "password123", Role.PARTNER);
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThrows(EmailAlreadyExistsException.class, () -> authService.signup(request));
        verify(emailOtpService, never()).consumeVerifiedSignup(anyString());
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
    void testGoogleLoginExistingGoogleAccountAuthenticatesAndPreservesRole() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", null);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("existing@google.com");
        payload.set("name", "Updated Google Name");

        User existingUser = new User(4L, "Existing User", "existing@google.com", null, Role.PARTNER, AuthProvider.GOOGLE);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("existing@google.com")).thenReturn(Optional.of(existingUser));
        when(jwtService.generateToken(existingUser)).thenReturn("existing-jwt");

        AuthResponse response = authService.googleLogin(request);

        assertNotNull(response);
        assertEquals(4L, response.getUserId());
        assertEquals("Existing User", response.getName());
        assertEquals(Role.PARTNER, response.getRole());
        assertEquals(AuthProvider.GOOGLE, response.getAuthProvider());
        assertEquals("existing-jwt", response.getToken());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void testGoogleLoginExistingLocalPartnerPreservesRolePasswordProviderAndLocalLogin() {
        GoogleAuthRequest googleRequest = new GoogleAuthRequest("valid-id-token", null);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("  Partner.User@Gmail.com ");
        payload.set("name", "Google Display Name");

        User localPartner = new User(
                5L,
                "Original Partner Name",
                "partner.user@gmail.com",
                "bcrypt-password-hash",
                Role.PARTNER,
                AuthProvider.LOCAL
        );

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("partner.user@gmail.com")).thenReturn(Optional.of(localPartner));
        when(jwtService.generateToken(localPartner)).thenReturn("google-login-jwt");

        AuthResponse googleResponse = authService.googleLogin(googleRequest);

        assertNotNull(googleResponse);
        assertEquals(5L, googleResponse.getUserId());
        assertEquals("Original Partner Name", googleResponse.getName());
        assertEquals("partner.user@gmail.com", googleResponse.getEmail());
        assertEquals(Role.PARTNER, googleResponse.getRole());
        assertEquals(AuthProvider.LOCAL, googleResponse.getAuthProvider());
        assertEquals("google-login-jwt", googleResponse.getToken());
        assertEquals("bcrypt-password-hash", localPartner.getPasswordHash());
        assertEquals(AuthProvider.LOCAL, localPartner.getAuthProvider());
        assertEquals(Role.PARTNER, localPartner.getRole());
        verify(userRepository, never()).save(any(User.class));

        // Verify LOCAL password login still works after Google authentication
        LoginRequest loginRequest = new LoginRequest("partner.user@gmail.com", "mySecretPass");
        when(passwordEncoder.matches("mySecretPass", "bcrypt-password-hash")).thenReturn(true);
        when(jwtService.generateToken(localPartner)).thenReturn("local-login-jwt");

        AuthResponse localResponse = authService.login(loginRequest);
        assertEquals("local-login-jwt", localResponse.getToken());
        assertEquals(Role.PARTNER, localResponse.getRole());
        assertEquals(AuthProvider.LOCAL, localResponse.getAuthProvider());
    }

    @Test
    void testGoogleLoginNewAccountCreatesCustomerUser() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", null);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("NewUser@Gmail.com");
        payload.set("name", "New Google User");

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("newuser@gmail.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(6L);
            return u;
        });
        when(jwtService.generateToken(any(User.class))).thenReturn("new-jwt");

        AuthResponse response = authService.googleLogin(request);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedEntity = userCaptor.getValue();

        assertEquals("New Google User", savedEntity.getName());
        assertEquals("newuser@gmail.com", savedEntity.getEmail());
        assertNull(savedEntity.getPasswordHash());
        assertEquals(Role.CUSTOMER, savedEntity.getRole());
        assertEquals(AuthProvider.GOOGLE, savedEntity.getAuthProvider());

        assertNotNull(response);
        assertEquals(6L, response.getUserId());
        assertEquals("New Google User", response.getName());
        assertEquals("newuser@gmail.com", response.getEmail());
        assertEquals(Role.CUSTOMER, response.getRole());
        assertEquals(AuthProvider.GOOGLE, response.getAuthProvider());
        assertEquals("new-jwt", response.getToken());
    }

    @Test
    void testGoogleLoginConcurrentDuplicateSaveFallsBackToExistingUser() {
        GoogleAuthRequest request = new GoogleAuthRequest("valid-id-token", null);

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("race@gmail.com");
        payload.set("name", "Race User");

        User existingWinner = new User(12L, "Race User", "race@gmail.com", null, Role.CUSTOMER, AuthProvider.GOOGLE);

        when(googleTokenVerifierService.verifyToken("valid-id-token")).thenReturn(payload);
        when(userRepository.findByEmail("race@gmail.com"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingWinner));
        when(userRepository.save(any(User.class))).thenThrow(new DataIntegrityViolationException("duplicate email"));
        when(jwtService.generateToken(existingWinner)).thenReturn("winner-jwt");

        AuthResponse response = authService.googleLogin(request);

        assertEquals(12L, response.getUserId());
        assertEquals("winner-jwt", response.getToken());
    }

    @Test
    void testGoogleLoginRejectsInvalidOrUnverifiedToken() {
        GoogleAuthRequest request = new GoogleAuthRequest("invalid-token", null);

        when(googleTokenVerifierService.verifyToken("invalid-token"))
                .thenThrow(new InvalidGoogleTokenException("Invalid or unverified Google ID token."));

        assertThrows(InvalidGoogleTokenException.class, () -> authService.googleLogin(request));
        verify(userRepository, never()).findByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
    }
}
