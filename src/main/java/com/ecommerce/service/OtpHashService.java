package com.ecommerce.service;

import io.jsonwebtoken.io.Decoders;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Computes and verifies HMAC-SHA256 digests for OTP codes using a dedicated OTP_SECRET.
 */
@Service
public class OtpHashService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_KEY_BYTES = 32;

    @Value("${app.otp.secret}")
    private String otpSecret;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private byte[] otpKeyBytes;

    @PostConstruct
    void validateConfiguration() {
        if (otpSecret == null || otpSecret.isBlank()) {
            throw new IllegalStateException("OTP_SECRET (app.otp.secret) must be configured and non-blank.");
        }
        try {
            otpKeyBytes = Decoders.BASE64.decode(otpSecret.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("OTP_SECRET must be a valid Base64-encoded key.", e);
        }
        if (otpKeyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("OTP_SECRET must decode to at least 256 bits (32 bytes).");
        }
        if (jwtSecret != null && !jwtSecret.isBlank()) {
            try {
                byte[] jwtKeyBytes = Decoders.BASE64.decode(jwtSecret.trim());
                if (MessageDigest.isEqual(otpKeyBytes, jwtKeyBytes)) {
                    throw new IllegalStateException("OTP_SECRET must be distinct from JWT_SECRET.");
                }
            } catch (IllegalArgumentException ignored) {
                // JwtService validates jwt.secret separately
            }
        }
    }

    public String hashOtp(String identifier, String purpose, String otpCode) {
        if (identifier == null || purpose == null || otpCode == null) {
            throw new IllegalArgumentException("OTP digest inputs must not be null.");
        }
        String payload = identifier.trim().toLowerCase() + "|" + purpose.trim().toUpperCase() + "|" + otpCode.trim();
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(otpKeyBytes, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Unable to compute OTP HMAC-SHA256 digest.", e);
        }
    }

    public boolean verifyOtp(String identifier, String purpose, String submittedCode, String storedHashHex) {
        if (storedHashHex == null || storedHashHex.length() != 64) {
            return false;
        }
        String expectedHex = hashOtp(identifier, purpose, submittedCode);
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                storedHashHex.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }
}
