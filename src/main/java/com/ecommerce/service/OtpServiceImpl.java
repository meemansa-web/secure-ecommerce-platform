package com.ecommerce.service;

import com.ecommerce.dto.request.SendOtpRequest;
import com.ecommerce.dto.request.VerifyOtpLoginRequest;
import com.ecommerce.dto.response.AuthResponse;
import com.ecommerce.dto.response.OtpResponse;
import com.ecommerce.entity.User;
import com.ecommerce.exception.ServiceUnavailableException;
import com.ecommerce.exception.TooManyRequestsException;
import com.ecommerce.exception.UserNotFoundException;
import com.ecommerce.repository.OtpVerificationRepository;
import com.ecommerce.repository.UserRepository;
import com.ecommerce.security.CustomerUserDetailService;
import com.ecommerce.security.JwtService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
public class OtpServiceImpl implements OtpService {

    private static final Logger logger = LoggerFactory.getLogger(OtpServiceImpl.class);
    private static final String PURPOSE_LOGIN = "LOGIN";

    private final UserRepository userRepository;
    private final OtpVerificationRepository otpVerificationRepository;
    private final OtpHashService otpHashService;
    private final OtpTransactionService otpTransactionService;
    private final JwtService jwtService;
    private final CustomerUserDetailService customerUserDetailService;
    private final EmailSenderService emailSenderService;
    private final SecureRandom secureRandom = new SecureRandom();

    public OtpServiceImpl(
            UserRepository userRepository,
            OtpVerificationRepository otpVerificationRepository,
            OtpHashService otpHashService,
            OtpTransactionService otpTransactionService,
            JwtService jwtService,
            CustomerUserDetailService customerUserDetailService,
            EmailSenderService emailSenderService
    ) {
        this.userRepository = userRepository;
        this.otpVerificationRepository = otpVerificationRepository;
        this.otpHashService = otpHashService;
        this.otpTransactionService = otpTransactionService;
        this.jwtService = jwtService;
        this.customerUserDetailService = customerUserDetailService;
        this.emailSenderService = emailSenderService;
    }

    @Override
    public OtpResponse sendLoginOtp(SendOtpRequest request) {
        String rawIdentifier = request.getIdentifier() != null ? request.getIdentifier().trim() : "";
        if (rawIdentifier.isEmpty()) {
            throw new IllegalArgumentException("Please enter a valid email address or mobile number");
        }

        String purpose = validateAndNormalizePurpose(request.getPurpose());
        boolean isEmail = rawIdentifier.contains("@");
        if (!isEmail) {
            throw new IllegalArgumentException("SMS OTP delivery is not currently available. Please use your registered email address.");
        }

        String channel = "EMAIL";
        String normalizedIdentifier = normalizeIdentifier(rawIdentifier, true);

        User user = findUserByIdentifier(rawIdentifier, normalizedIdentifier, true);
        if (user == null) {
            throw new UserNotFoundException("No account registered with this email address. Please sign up first.");
        }

        validateAccountStatus(user);

        // Resend cooldown verification (60 seconds)
        otpVerificationRepository
                .findTopByIdentifierAndPurposeOrderByCreatedAtDesc(normalizedIdentifier, purpose)
                .ifPresent(existingOtp -> {
                    if (!existingOtp.isVerified()
                            && existingOtp.getAttempts() < OtpTransactionService.MAX_ATTEMPTS
                            && existingOtp.getCreatedAt() != null) {
                        long secondsSince = java.time.Duration.between(existingOtp.getCreatedAt(), LocalDateTime.now()).getSeconds();
                        if (secondsSince < 60) {
                            long waitTime = 60 - secondsSince;
                            throw new TooManyRequestsException("Please wait " + waitTime + " seconds before requesting another verification code.");
                        }
                    }
                });

        // Generate cryptographically secure 6-digit OTP and store only its HMAC-SHA256 digest
        int randomPin = 100000 + secureRandom.nextInt(900000);
        String otpCode = String.valueOf(randomPin);
        String hashedOtp = otpHashService.hashOtp(normalizedIdentifier, purpose, otpCode);
        LocalDateTime expiryTime = LocalDateTime.now().plusMinutes(5);

        otpTransactionService.saveNewOtpInvalidatingPrevious(
                normalizedIdentifier,
                hashedOtp,
                expiryTime,
                purpose
        );

        String maskedIdentifier = maskIdentifier(rawIdentifier, true);

        try {
            emailSenderService.sendOtpEmail(user.getEmail(), otpCode);
        } catch (Exception e) {
            logger.error("Failed to dispatch OTP email via SMTP for {}", maskedIdentifier);
            throw new ServiceUnavailableException("Unable to deliver verification code to your email. Please try again later.", e);
        }

        logger.info("[OTP DISPATCH] Dispatched to {} ({}) for user {} (Role: {})",
                maskedIdentifier, channel, user.getUsername(), user.getRole()
        );

        String clientMessage = "A 6-digit verification code has been dispatched to your registered email address (" + maskedIdentifier + ").";

        return new OtpResponse(
                true,
                clientMessage,
                maskedIdentifier,
                channel,
                300
        );
    }

    @Override
    public AuthResponse verifyOtpAndLogin(VerifyOtpLoginRequest request) {
        String rawIdentifier = request.getIdentifier() != null ? request.getIdentifier().trim() : "";
        String submittedCode = request.getOtpCode() != null ? request.getOtpCode().trim() : "";

        if (rawIdentifier.isEmpty()) {
            throw new IllegalArgumentException("Email address or phone number is required");
        }
        if (submittedCode.length() != 6 || !submittedCode.matches("\\d{6}")) {
            throw new IllegalArgumentException("Please enter a valid 6-digit verification code");
        }

        String purpose = validateAndNormalizePurpose(request.getPurpose());
        boolean isEmail = rawIdentifier.contains("@");
        String normalizedIdentifier = normalizeIdentifier(rawIdentifier, isEmail);

        User user = findUserByIdentifier(rawIdentifier, normalizedIdentifier, isEmail);
        if (user == null) {
            throw new UserNotFoundException("Account not found. Please register first.");
        }

        validateAccountStatus(user);

        OtpTransactionService.OtpCheckResult checkResult = otpTransactionService.verifyAndConsumeOtp(
                normalizedIdentifier,
                rawIdentifier,
                purpose,
                submittedCode,
                user.getId()
        );

        if (!checkResult.valid()) {
            throw new IllegalArgumentException(checkResult.errorMessage());
        }

        UserDetails userDetails = customerUserDetailService.loadUserByUsername(user.getEmail());
        String accessToken = jwtService.generateToken(userDetails, user.getTokenVersion());

        logger.info("User '{}' successfully authenticated via OTP login ({})",
                maskIdentifier(user.getEmail(), true), isEmail ? "EMAIL" : "SMS");

        return new AuthResponse(
                accessToken,
                "Bearer",
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole().name()
        );
    }

    private String validateAndNormalizePurpose(String rawPurpose) {
        String normalized = (rawPurpose == null || rawPurpose.isBlank())
                ? PURPOSE_LOGIN
                : rawPurpose.trim().toUpperCase();
        if (!PURPOSE_LOGIN.equals(normalized)) {
            throw new IllegalArgumentException("Unsupported OTP purpose: " + normalized);
        }
        return normalized;
    }

    private void validateAccountStatus(User user) {
        if (user.isAccountLocaked()) {
            throw new IllegalArgumentException("This account has been locked due to security reasons. Please contact support.");
        }
        if (!user.isEnabled()) {
            throw new IllegalArgumentException("This account is currently disabled. Please contact customer support.");
        }
    }

    private String normalizeIdentifier(String identifier, boolean isEmail) {
        if (isEmail) {
            return identifier.trim().toLowerCase();
        }
        String digits = identifier.replaceAll("[^0-9]", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits.substring(2);
        }
        return digits.length() >= 10 ? digits : identifier.trim();
    }

    private User findUserByIdentifier(String raw, String normalized, boolean isEmail) {
        if (isEmail) {
            return userRepository.findByEmailIgnoreCase(normalized)
                    .orElseGet(() -> userRepository.findByEmailIgnoreCase(raw).orElse(null));
        }

        return userRepository.findByPhoneNumber(normalized)
                .orElseGet(() -> userRepository.findByPhoneNumber(raw)
                        .orElseGet(() -> userRepository.findByEmailOrPhoneNumber(raw).orElse(null)));
    }

    private String maskIdentifier(String identifier, boolean isEmail) {
        if (isEmail) {
            int atIndex = identifier.indexOf('@');
            if (atIndex <= 2) {
                return identifier;
            }
            String local = identifier.substring(0, atIndex);
            String domain = identifier.substring(atIndex);
            String maskedLocal = local.charAt(0) + "***" + local.charAt(local.length() - 1);
            return maskedLocal + domain;
        }

        String digits = identifier.replaceAll("[^0-9]", "");
        if (digits.length() >= 10) {
            String last4 = digits.substring(digits.length() - 4);
            return "+91 ******" + last4;
        }
        return identifier;
    }
}
