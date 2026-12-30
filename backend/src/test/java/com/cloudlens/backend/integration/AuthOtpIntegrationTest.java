package com.cloudlens.backend.integration;

import com.cloudlens.backend.entity.EmailOtpChallenge;
import com.cloudlens.backend.entity.OtpRateLimit;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.repository.EmailOtpChallengeRepository;
import com.cloudlens.backend.repository.OtpRateLimitRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.service.GoogleTokenVerifierService;
import com.cloudlens.backend.service.OtpCleanupService;
import com.cloudlens.backend.service.OtpRateLimitService;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "cloudlens.scheduling.enabled=false",
        "cloudlens.otp.rate-limit.email-max-requests=5",
        "cloudlens.otp.rate-limit.email-window-seconds=3600",
        "cloudlens.otp.rate-limit.ip-max-requests=15",
        "cloudlens.otp.rate-limit.ip-window-seconds=900",
        "cloudlens.otp.rate-limit.global-max-requests=200",
        "cloudlens.otp.rate-limit.global-window-seconds=60"
})
@AutoConfigureMockMvc
class AuthOtpIntegrationTest {

    private static final Pattern SIX_DIGIT_PATTERN = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EmailOtpChallengeRepository challengeRepository;

    @Autowired
    private OtpRateLimitRepository rateLimitRepository;

    @Autowired
    private OtpCleanupService otpCleanupService;

    @Autowired
    private OtpRateLimitService otpRateLimitService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private JavaMailSender javaMailSender;

    @MockitoBean
    private GoogleTokenVerifierService googleTokenVerifierService;

    private final List<String> emailsToCleanup = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(javaMailSender.createMimeMessage())
                .thenAnswer(inv -> new MimeMessage((Session) null));
        rateLimitRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        for (String email : emailsToCleanup) {
            userRepository.findByEmail(email).ifPresent(userRepository::delete);
            challengeRepository.findByEmail(email).ifPresent(challengeRepository::delete);
        }
        emailsToCleanup.clear();
        rateLimitRepository.deleteAll();
    }

    private String trackEmail(String email) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        emailsToCleanup.add(normalized);
        userRepository.findByEmail(normalized).ifPresent(userRepository::delete);
        challengeRepository.findByEmail(normalized).ifPresent(challengeRepository::delete);
        return normalized;
    }

    private String captureLatestOtpFromMailSender() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, atLeastOnce()).send(captor.capture());
        List<MimeMessage> messages = captor.getAllValues();
        MimeMessage latest = messages.get(messages.size() - 1);
        String bodyText = extractText(latest);
        Matcher matcher = SIX_DIGIT_PATTERN.matcher(bodyText);
        assertTrue(matcher.find(), "Expected a 6-digit OTP in email body");
        return matcher.group(1);
    }

    private String extractText(Part part) throws Exception {
        Object content = part.getContent();
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof Multipart multipart) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bodyPart = multipart.getBodyPart(i);
                sb.append(extractText(bodyPart)).append('\n');
            }
            return sb.toString();
        }
        return "";
    }

    @Test
    void testSignupWithoutVerificationIsRejected() throws Exception {
        String email = trackEmail("otp.unverified@cloudlens.test");

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Unverified User",
                                  "email": "%s",
                                  "password": "password123",
                                  "role": "CUSTOMER"
                                }
                                """.formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Email verification is required")));

        assertTrue(userRepository.findByEmail(email).isEmpty());
    }

    @Test
    void testFullOtpVerificationSignupLoginDuplicateAndAccountEnumerationConsistency() throws Exception {
        String email = trackEmail("Otp.Verified+Tag@CloudLens.Test");

        // 1. Send OTP (using mixed case + dot + plus suffix)
        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"Otp.Verified+Tag@CloudLens.Test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cooldownSeconds").value(60))
                .andExpect(jsonPath("$.expiresInSeconds").value(600));

        String otp = captureLatestOtpFromMailSender();

        EmailOtpChallenge stored = challengeRepository.findByEmail(email).orElseThrow();
        assertNotEquals(otp, stored.getOtpHash());
        assertFalse(stored.getOtpHash().contains(otp));
        assertTrue(stored.getOtpHash().contains(":"));

        // 2. Resend immediately triggers cooldown 429 + Retry-After header
        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // 3. Verify OTP
        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"  OTP.VERIFIED+TAG@cloudlens.test \",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.verificationExpiresInSeconds").value(900));

        // 4. Signup succeeds and returns JWT
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Verified Partner",
                                  "email": "%s",
                                  "password": "password123",
                                  "role": "PARTNER"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("PARTNER"))
                .andExpect(jsonPath("$.authProvider").value("LOCAL"));

        User createdUser = userRepository.findByEmail(email).orElseThrow();
        assertTrue(passwordEncoder.matches("password123", createdUser.getPasswordHash()));

        // 5. Existing login works
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "password123"
                                }
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value(email));

        // 6. Reuse of already consumed OTP fails
        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isBadRequest());

        // 7. Duplicate-email signup preserves 409 Conflict
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Duplicate Partner",
                                  "email": "%s",
                                  "password": "password123",
                                  "role": "PARTNER"
                                }
                                """.formatted(email)))
                .andExpect(status().isConflict());

        // 8. Registered email account enumeration check: identical 200 on first send (after cooldown cleared),
        //    no email sent, and identical 429 on immediate repeat
        challengeRepository.findByEmail(email).ifPresent(c -> {
            c.setLastSentAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(120));
            challengeRepository.save(c);
        });
        clearInvocations(javaMailSender);

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cooldownSeconds").value(60))
                .andExpect(jsonPath("$.expiresInSeconds").value(600));
        verify(javaMailSender, never()).send(any(MimeMessage.class));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void testPostgreSqlPerIpAndUntrustedForwardedHeaderRateLimiting() throws Exception {
        // Because trust-forwarded-headers=false, spoofing X-Forwarded-For with different IPs
        // does NOT bypass the per-IP limit (15 requests per 15 min for 127.0.0.1).
        for (int i = 0; i < 15; i++) {
            String email = trackEmail("ip.limit." + i + "@cloudlens.test");
            mockMvc.perform(post("/api/auth/signup/send-otp")
                            .header("X-Forwarded-For", "203.0.113." + (i + 1))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\"}"))
                    .andExpect(status().isOk());
        }

        String blockedEmail = trackEmail("ip.limit.blocked@cloudlens.test");
        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .header("X-Forwarded-For", "203.0.113.200")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + blockedEmail + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Verify raw IP is never stored in otp_rate_limits
        List<OtpRateLimit> entries = rateLimitRepository.findAll();
        assertTrue(entries.stream().noneMatch(e -> e.getRateKey().contains("127.0.0.1")));
        assertTrue(entries.stream().anyMatch(e -> e.getRateKey().equals(otpRateLimitService.hashIpForRateLimitKey("127.0.0.1"))));
    }

    @Test
    void testConcurrentSendAndConcurrentSignupAreSerializedSafely() throws Exception {
        String email = trackEmail("otp.concurrent@cloudlens.test");

        // Concurrent send-otp: exactly 1 succeeds with 200, others fail with 429 cooldown
        int threads = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch sendStart = new CountDownLatch(1);
        List<Future<Integer>> sendResults = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final String ip = "198.51.100." + (i + 1);
            sendResults.add(executor.submit(() -> {
                sendStart.await();
                MvcResult res = mockMvc.perform(post("/api/auth/signup/send-otp")
                                .with(req -> {
                                    req.setRemoteAddr(ip);
                                    return req;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"" + email + "\"}"))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }
        sendStart.countDown();

        int okCount = 0;
        int tooManyCount = 0;
        for (Future<Integer> future : sendResults) {
            int status = future.get();
            if (status == 200) okCount++;
            else if (status == 429) tooManyCount++;
        }
        assertEquals(1, okCount);
        assertEquals(threads - 1, tooManyCount);
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));

        String otp = captureLatestOtpFromMailSender();

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isOk());

        // Concurrent signup: exactly 1 creates the user (201), others fail (400 or 409)
        CountDownLatch signupStart = new CountDownLatch(1);
        List<Future<Integer>> signupResults = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            signupResults.add(executor.submit(() -> {
                signupStart.await();
                MvcResult res = mockMvc.perform(post("/api/auth/signup")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "name": "Concurrent User",
                                          "email": "%s",
                                          "password": "password123",
                                          "role": "CUSTOMER"
                                        }
                                        """.formatted(email)))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }
        signupStart.countDown();

        int createdCount = 0;
        int rejectedCount = 0;
        for (Future<Integer> future : signupResults) {
            int status = future.get();
            if (status == 201) createdCount++;
            else if (status == 400 || status == 409) rejectedCount++;
        }
        executor.shutdownNow();

        assertEquals(1, createdCount);
        assertEquals(threads - 1, rejectedCount);
        assertTrue(userRepository.findByEmail(email).isPresent());
    }

    @Test
    void testVerifiedEmailMismatchRejected() throws Exception {
        String verifiedEmail = trackEmail("otp.alice@cloudlens.test");
        String differentEmail = trackEmail("otp.bob@cloudlens.test");

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + verifiedEmail + "\"}"))
                .andExpect(status().isOk());
        String otp = captureLatestOtpFromMailSender();

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + verifiedEmail + "\",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Bob",
                                  "email": "%s",
                                  "password": "password123",
                                  "role": "CUSTOMER"
                                }
                                """.formatted(differentEmail)))
                .andExpect(status().isBadRequest());

        assertTrue(userRepository.findByEmail(differentEmail).isEmpty());
    }

    @Test
    void testIncorrectOtpAndFiveAttemptLimitPersistsAcrossRequests() throws Exception {
        String email = trackEmail("otp.attempts@cloudlens.test");

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk());
        String validOtp = captureLatestOtpFromMailSender();
        String wrongOtp = validOtp.equals("000000") ? "999999" : "000000";

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/auth/signup/verify-otp")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\",\"otp\":\"" + wrongOtp + "\"}"))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"otp\":\"" + wrongOtp + "\"}"))
                .andExpect(status().isTooManyRequests());

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"otp\":\"" + validOtp + "\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void testExpiredOtpIsRejected() throws Exception {
        String email = trackEmail("otp.expired@cloudlens.test");

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk());
        String otp = captureLatestOtpFromMailSender();

        EmailOtpChallenge challenge = challengeRepository.findByEmail(email).orElseThrow();
        challenge.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        challengeRepository.save(challenge);

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("expired")));
    }

    @Test
    void testSmtpDeliveryFailureRollsBackChallengeAndCooldown() throws Exception {
        String email = trackEmail("otp.smtpfail@cloudlens.test");

        doThrow(new MailSendException("SMTP connection refused"))
                .when(javaMailSender).send(any(MimeMessage.class));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isServiceUnavailable());

        assertTrue(challengeRepository.findByEmail(email).isEmpty());

        // Subsequent send succeeds immediately without a phantom 60s cooldown
        doNothing().when(javaMailSender).send(any(MimeMessage.class));
        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void testCleanupDeletesOnlyExpiredConsumedAndAbandonedChallenges() {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);

        String activeEmail = trackEmail("cleanup.active@cloudlens.test");
        EmailOtpChallenge active = new EmailOtpChallenge();
        active.setEmail(activeEmail);
        active.setOtpHash("salt:hash");
        active.setExpiresAt(nowUtc.plusMinutes(9));
        active.setLastSentAt(nowUtc);
        active.setInvalidated(false);
        challengeRepository.save(active);

        String validVerifiedEmail = trackEmail("cleanup.verified@cloudlens.test");
        EmailOtpChallenge validVerified = new EmailOtpChallenge();
        validVerified.setEmail(validVerifiedEmail);
        validVerified.setOtpHash("salt:hash");
        validVerified.setExpiresAt(nowUtc.minusMinutes(5));
        validVerified.setLastSentAt(nowUtc.minusMinutes(10));
        validVerified.setVerifiedAt(nowUtc.minusMinutes(2));
        validVerified.setVerificationExpiresAt(nowUtc.plusMinutes(13));
        validVerified.setInvalidated(false);
        challengeRepository.save(validVerified);

        String consumedOldEmail = trackEmail("cleanup.consumed@cloudlens.test");
        EmailOtpChallenge consumedOld = new EmailOtpChallenge();
        consumedOld.setEmail(consumedOldEmail);
        consumedOld.setOtpHash("salt:hash");
        consumedOld.setExpiresAt(nowUtc.minusHours(30));
        consumedOld.setLastSentAt(nowUtc.minusHours(30));
        consumedOld.setVerifiedAt(nowUtc.minusHours(29));
        consumedOld.setVerificationExpiresAt(nowUtc.minusHours(28));
        consumedOld.setConsumedAt(nowUtc.minusHours(29));
        consumedOld.setInvalidated(true);
        challengeRepository.save(consumedOld);

        String expiredOldEmail = trackEmail("cleanup.expired@cloudlens.test");
        EmailOtpChallenge expiredOld = new EmailOtpChallenge();
        expiredOld.setEmail(expiredOldEmail);
        expiredOld.setOtpHash("salt:hash");
        expiredOld.setExpiresAt(nowUtc.minusHours(30));
        expiredOld.setLastSentAt(nowUtc.minusHours(30));
        expiredOld.setInvalidated(false);
        challengeRepository.save(expiredOld);

        OtpCleanupService.CleanupSummary summary = otpCleanupService.cleanupExpiredRecords();

        assertTrue(summary.challengesDeleted() >= 2);
        assertTrue(challengeRepository.findByEmail(activeEmail).isPresent());
        assertTrue(challengeRepository.findByEmail(validVerifiedEmail).isPresent());
        assertTrue(challengeRepository.findByEmail(consumedOldEmail).isEmpty());
        assertTrue(challengeRepository.findByEmail(expiredOldEmail).isEmpty());
    }

    @Test
    void testScheduledCleanupExecutesWithinTransactionAndDeletesEligibleRecords() {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);

        String activeEmail = trackEmail("scheduled.active@cloudlens.test");
        EmailOtpChallenge active = new EmailOtpChallenge();
        active.setEmail(activeEmail);
        active.setOtpHash("salt:hash");
        active.setExpiresAt(nowUtc.plusMinutes(9));
        active.setLastSentAt(nowUtc);
        active.setInvalidated(false);
        challengeRepository.save(active);

        String expiredOldEmail = trackEmail("scheduled.expired@cloudlens.test");
        EmailOtpChallenge expiredOld = new EmailOtpChallenge();
        expiredOld.setEmail(expiredOldEmail);
        expiredOld.setOtpHash("salt:hash");
        expiredOld.setExpiresAt(nowUtc.minusHours(30));
        expiredOld.setLastSentAt(nowUtc.minusHours(30));
        expiredOld.setInvalidated(false);
        challengeRepository.save(expiredOld);

        OtpRateLimit expiredRateLimit = new OtpRateLimit();
        expiredRateLimit.setRateKey("IP:scheduled-expired-test");
        expiredRateLimit.setWindowStartedAt(nowUtc.minusHours(30));
        expiredRateLimit.setRequestCount(3);
        rateLimitRepository.save(expiredRateLimit);

        OtpRateLimit activeRateLimit = new OtpRateLimit();
        activeRateLimit.setRateKey("IP:scheduled-active-test");
        activeRateLimit.setWindowStartedAt(nowUtc.minusMinutes(1));
        activeRateLimit.setRequestCount(1);
        rateLimitRepository.save(activeRateLimit);

        otpCleanupService.scheduledCleanup();

        assertTrue(challengeRepository.findByEmail(activeEmail).isPresent());
        assertTrue(challengeRepository.findByEmail(expiredOldEmail).isEmpty());
        assertTrue(rateLimitRepository.findByRateKey("IP:scheduled-expired-test").isEmpty());
        assertTrue(rateLimitRepository.findByRateKey("IP:scheduled-active-test").isPresent());
    }

    @Test
    void testGoogleAuthenticationContinuesWorkingWithoutOtp() throws Exception {
        String email = trackEmail("otp.google@cloudlens.test");

        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail(email);
        payload.set("name", "Google User");
        payload.setEmailVerified(true);

        when(googleTokenVerifierService.verifyToken("valid-google-token")).thenReturn(payload);

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"valid-google-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.authProvider").value(AuthProvider.GOOGLE.name()))
                .andExpect(jsonPath("$.role").value(Role.CUSTOMER.name()));
    }
}
