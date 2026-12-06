package com.ecommerce.service;

import com.ecommerce.dto.request.SendOtpRequest;
import com.ecommerce.dto.request.VerifyOtpLoginRequest;
import com.ecommerce.dto.response.AuthResponse;
import com.ecommerce.dto.response.OtpResponse;
import com.ecommerce.entity.OtpVerification;
import com.ecommerce.entity.User;
import com.ecommerce.enums.Role;
import com.ecommerce.exception.UserNotFoundException;
import com.ecommerce.repository.OtpVerificationRepository;
import com.ecommerce.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
public class OtpServiceTest {

    @Autowired
    private OtpService otpService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OtpVerificationRepository otpVerificationRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private EmailSenderService emailSenderService;

    private final String testEmail = "otptestuser@example.com";
    private User testUser;

    @BeforeEach
    void setUp() {
        otpVerificationRepository.deleteAll();
        userRepository.findByEmail(testEmail).ifPresent(userRepository::delete);

        testUser = new User();
        testUser.setUsername("otptestuser");
        testUser.setEmail(testEmail);
        testUser.setPhoneNumber("9876543210");
        testUser.setFirstname("OTP");
        testUser.setLastname("Tester");
        testUser.setPassword(passwordEncoder.encode("Password123!"));
        testUser.setRole(Role.CUSTOMER);
        testUser.setEnabled(true);
        testUser.setAccountLocaked(false);
        testUser = userRepository.save(testUser);
    }

    @AfterEach
    void tearDown() {
        otpVerificationRepository.deleteAll();
        userRepository.findByEmail(testEmail).ifPresent(userRepository::delete);
    }

    @Test
    @DisplayName("Should successfully send OTP to existing email and hash stored code")
    void testSendOtpByEmailSuccess() {
        SendOtpRequest request = new SendOtpRequest(testEmail, "LOGIN");
        OtpResponse response = otpService.sendLoginOtp(request);

        assertNotNull(response);
        assertTrue(response.isSuccess());
        assertEquals("EMAIL", response.getChannel());
        assertNotNull(response.getMaskedIdentifier());

        OtpVerification stored = otpVerificationRepository
                .findTopByIdentifierAndPurposeOrderByCreatedAtDesc(testEmail, "LOGIN")
                .orElse(null);
        assertNotNull(stored);
        assertEquals(64, stored.getOtpCode().length());
    }

    @Test
    @DisplayName("Should reject unimplemented SMS OTP request instead of reporting false success")
    void testSendOtpByPhoneRejected() {
        SendOtpRequest request = new SendOtpRequest("9876543210", "LOGIN");
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> otpService.sendLoginOtp(request)
        );
        assertTrue(ex.getMessage().contains("SMS OTP delivery is not currently available"));
    }

    @Test
    @DisplayName("Should throw UserNotFoundException if email identifier does not exist")
    void testSendOtpUserNotFound() {
        SendOtpRequest request = new SendOtpRequest("nonexistentuser999@example.com", "LOGIN");
        assertThrows(UserNotFoundException.class, () -> otpService.sendLoginOtp(request));
    }

    @Test
    @DisplayName("Should verify valid OTP and return authenticated JWT response")
    void testVerifyOtpAndLoginSuccess() {
        otpService.sendLoginOtp(new SendOtpRequest(testEmail, "LOGIN"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSenderService).sendOtpEmail(eq(testEmail), otpCaptor.capture());

        VerifyOtpLoginRequest verifyReq = new VerifyOtpLoginRequest(testEmail, otpCaptor.getValue());
        AuthResponse authResponse = otpService.verifyOtpAndLogin(verifyReq);

        assertNotNull(authResponse);
        assertNotNull(authResponse.getAccessToken());
        assertEquals("Bearer", authResponse.getTokenType());
        assertEquals(testEmail, authResponse.getEmail());
        assertEquals("CUSTOMER", authResponse.getRole());
    }

    @Test
    @DisplayName("Should persist failed OTP attempt across thrown exception and lock out after 5 attempts")
    void testVerifyOtpFailedAttemptPersistenceAndMaxLimit() {
        otpService.sendLoginOtp(new SendOtpRequest(testEmail, "LOGIN"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSenderService).sendOtpEmail(eq(testEmail), otpCaptor.capture());
        String validCode = otpCaptor.getValue();
        String wrongCode = validCode.equals("000000") ? "111111" : "000000";

        for (int attempt = 1; attempt <= 5; attempt++) {
            VerifyOtpLoginRequest verifyReq = new VerifyOtpLoginRequest(testEmail, wrongCode);
            assertThrows(IllegalArgumentException.class, () -> otpService.verifyOtpAndLogin(verifyReq));

            OtpVerification persisted = otpVerificationRepository
                    .findTopByIdentifierAndPurposeOrderByCreatedAtDesc(testEmail, "LOGIN")
                    .orElseThrow();
            assertEquals(attempt, persisted.getAttempts());
        }

        // 6th attempt even with the valid code must be rejected
        IllegalArgumentException lockoutEx = assertThrows(
                IllegalArgumentException.class,
                () -> otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(testEmail, validCode))
        );
        assertTrue(lockoutEx.getMessage().contains("Too many incorrect attempts"));
    }
}
