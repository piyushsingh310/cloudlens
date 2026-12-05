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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS_MSG = "Invalid email or password.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GoogleTokenVerifierService googleTokenVerifierService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       GoogleTokenVerifierService googleTokenVerifierService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.googleTokenVerifierService = googleTokenVerifierService;
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        if (request.getRole() != Role.PARTNER && request.getRole() != Role.CUSTOMER) {
            throw new IllegalArgumentException("Role must be either PARTNER or CUSTOMER");
        }

        String normalizedEmail = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyExistsException("Email is already registered");
        }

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
        String normalizedEmail = request.getEmail().trim().toLowerCase();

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

    @Transactional
    public AuthResponse googleLogin(GoogleAuthRequest request) {
        GoogleIdToken.Payload payload = googleTokenVerifierService.verifyToken(request.getIdToken());

        String email = payload.getEmail().trim().toLowerCase();
        String name = (String) payload.get("name");
        if (name == null || name.trim().isEmpty()) {
            name = email.split("@")[0];
        }

        Optional<User> existingUserOpt = userRepository.findByEmail(email);

        User userToAuthenticate;

        if (existingUserOpt.isPresent()) {
            User existingUser = existingUserOpt.get();

            // An existing account may authenticate through Google only if authProvider == GOOGLE.
            // If the provider is LOCAL, null, or anything other than GOOGLE, reject authentication.
            if (existingUser.getAuthProvider() != AuthProvider.GOOGLE) {
                throw new AccountConflictException(
                        "An account with this email already exists using a different authentication method. Please sign in with your original method."
                );
            }

            // Existing GOOGLE account: preserve existing role, never overwrite
            userToAuthenticate = existingUser;
        } else {
            // New Google account creation: only PARTNER or CUSTOMER allowed (no ADMIN)
            if (request.getRole() == null || (request.getRole() != Role.PARTNER && request.getRole() != Role.CUSTOMER)) {
                throw new IllegalArgumentException("Role must be either PARTNER or CUSTOMER");
            }

            User newUser = new User(
                    name.trim(),
                    email,
                    null, // Google-only accounts have null passwordHash
                    request.getRole(),
                    AuthProvider.GOOGLE
            );

            userToAuthenticate = userRepository.save(newUser);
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
