package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.AuthResponse;
import com.cloudlens.backend.dto.GoogleAuthRequest;
import com.cloudlens.backend.dto.LoginRequest;
import com.cloudlens.backend.dto.SendSignupOtpRequest;
import com.cloudlens.backend.dto.SendSignupOtpResponse;
import com.cloudlens.backend.dto.SignupRequest;
import com.cloudlens.backend.dto.VerifySignupOtpRequest;
import com.cloudlens.backend.dto.VerifySignupOtpResponse;
import com.cloudlens.backend.security.ClientIpResolver;
import com.cloudlens.backend.service.AuthService;
import com.cloudlens.backend.service.EmailOtpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final EmailOtpService emailOtpService;
    private final ClientIpResolver clientIpResolver;

    public AuthController(AuthService authService,
                          EmailOtpService emailOtpService,
                          ClientIpResolver clientIpResolver) {
        this.authService = authService;
        this.emailOtpService = emailOtpService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/signup/send-otp")
    public ResponseEntity<SendSignupOtpResponse> sendSignupOtp(@Valid @RequestBody SendSignupOtpRequest request,
                                                               HttpServletRequest httpRequest) {
        String clientIp = clientIpResolver.resolveClientIp(httpRequest);
        SendSignupOtpResponse response = emailOtpService.sendSignupOtp(request.getEmail(), clientIp);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/signup/verify-otp")
    public ResponseEntity<VerifySignupOtpResponse> verifySignupOtp(@Valid @RequestBody VerifySignupOtpRequest request) {
        VerifySignupOtpResponse response = emailOtpService.verifySignupOtp(request.getEmail(), request.getOtp());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/signup")
    public ResponseEntity<AuthResponse> signup(@Valid @RequestBody SignupRequest request) {
        AuthResponse response = authService.signup(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/google")
    public ResponseEntity<AuthResponse> googleLogin(@Valid @RequestBody GoogleAuthRequest request) {
        AuthResponse response = authService.googleLogin(request);
        return ResponseEntity.ok(response);
    }
}
