package com.ecommerce.service;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@SpringBootTest
@ActiveProfiles("test")
public class RealEmailSendTest {

    @Autowired
    private EmailSenderService emailSenderService;

    @Test
    @Disabled("Disabled by default: set TEST_MAIL_RECIPIENT and SMTP credentials to run manual email verification")
    @DisplayName("Manual test for sending live OTP email using configured recipient")
    void testSendRealEmail() {
        String recipient = System.getenv().getOrDefault("TEST_MAIL_RECIPIENT", "test@example.com");
        assertDoesNotThrow(() -> emailSenderService.sendOtpEmail(recipient, "789456"));
    }
}
