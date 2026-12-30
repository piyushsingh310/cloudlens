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
import com.cloudlens.backend.exception.InvalidGoogleTokenException;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.JwtService;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS_MSG = "Invalid email or password.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GoogleTokenVerifierService googleTokenVerifierService;
    private final EmailOtpService emailOtpService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       GoogleTokenVerifierService googleTokenVerifierService,
                       EmailOtpService emailOtpService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.googleTokenVerifierService = googleTokenVerifierService;
        this.emailOtpService = emailOtpService;
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        if (request.getRole() != Role.PARTNER && request.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException("Role must be either PARTNER or CUSTOMER");
        }

        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyExistsException("Email is already registered");
        }

        emailOtpService.consumeVerifiedSignup(normalizedEmail);

        String hashedPassword = passwordEncoder.encode(request.getPassword());

        User user = new User(
                request.getName().trim(),
                normalizedEmail,
                hashedPassword,
                request.getRole(),
                AuthProvider.LOCAL
        );

        User savedUser = userRepository.save(user);
        String token = jwtService.generateToken(savedUser);

        return new AuthResponse(
                token,
                savedUser.getId(),
                savedUser.getName(),
                savedUser.getEmail(),
                savedUser.getRole(),
                savedUser.getAuthProvider()
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new BadCredentialsException(INVALID_CREDENTIALS_MSG));

        // Reject accounts that cannot use local password authentication (e.g. Google-only or missing password hash)
        if (user.getAuthProvider() != AuthProvider.LOCAL || user.getPasswordHash() == null) {
            throw new BadCredentialsException(INVALID_CREDENTIALS_MSG);
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BadCredentialsException(INVALID_CREDENTIALS_MSG);
        }

        String token = jwtService.generateToken(user);

        return new AuthResponse(
                token,
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getAuthProvider()
        );
    }

    public AuthResponse googleLogin(GoogleAuthRequest request) {
        GoogleIdToken.Payload payload = googleTokenVerifierService.verifyToken(request.getIdToken());

        String rawEmail = payload.getEmail();
        if (rawEmail == null || rawEmail.trim().isEmpty()) {
            throw new InvalidGoogleTokenException("Invalid or unverified Google ID token.");
        }
        String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);

        String profileName = (String) payload.get("name");
        String resolvedName = (profileName != null && !profileName.trim().isEmpty())
                ? profileName.trim()
                : normalizedEmail.split("@")[0];

        Optional<User> existingUserOpt = userRepository.findByEmail(normalizedEmail);

        User userToAuthenticate;

        if (existingUserOpt.isPresent()) {
            // Preserve existing account's id, name, role, passwordHash, and authProvider
            // regardless of whether authProvider is LOCAL or GOOGLE.
            userToAuthenticate = existingUserOpt.get();
        } else {
            User newUser = new User(
                    resolvedName,
                    normalizedEmail,
                    null, // Google-only accounts have null passwordHash
                    Role.CUSTOMER,
                    AuthProvider.GOOGLE
            );

            try {
                userToAuthenticate = userRepository.save(newUser);
            } catch (DataIntegrityViolationException ex) {
                userToAuthenticate = userRepository.findByEmail(normalizedEmail)
                        .orElseThrow(() -> ex);
            }
        }

        String token = jwtService.generateToken(userToAuthenticate);

        return new AuthResponse(
                token,
                userToAuthenticate.getId(),
                userToAuthenticate.getName(),
                userToAuthenticate.getEmail(),
                userToAuthenticate.getRole(),
                userToAuthenticate.getAuthProvider()
        );
    }
}
