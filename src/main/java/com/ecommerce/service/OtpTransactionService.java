package com.ecommerce.service;

import com.ecommerce.entity.OtpVerification;
import com.ecommerce.entity.User;
import com.ecommerce.exception.UserNotFoundException;
import com.ecommerce.repository.OtpVerificationRepository;
import com.ecommerce.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Separate Spring-managed transactional boundary for OTP issuance and pessimistic-locked
 * verification/attempt persistence. Returning an explicit result (rather than throwing
 * inside the transaction) guarantees failed attempt increments commit while holding the row lock.
 */
@Service
public class OtpTransactionService {

    public static final int MAX_ATTEMPTS = 5;

    private final OtpVerificationRepository otpVerificationRepository;
    private final UserRepository userRepository;
    private final OtpHashService otpHashService;

    public OtpTransactionService(
            OtpVerificationRepository otpVerificationRepository,
            UserRepository userRepository,
            OtpHashService otpHashService
    ) {
        this.otpVerificationRepository = otpVerificationRepository;
        this.userRepository = userRepository;
        this.otpHashService = otpHashService;
    }

    @Transactional
    public void saveNewOtpInvalidatingPrevious(
            String normalizedIdentifier,
            String hashedOtp,
            LocalDateTime expiryTime,
            String purpose
    ) {
        otpVerificationRepository.invalidateUnverifiedOtps(normalizedIdentifier, purpose, MAX_ATTEMPTS);
        OtpVerification otp = new OtpVerification(normalizedIdentifier, hashedOtp, expiryTime, purpose);
        otpVerificationRepository.save(otp);
    }

    @Transactional
    public OtpCheckResult verifyAndConsumeOtp(
            String normalizedIdentifier,
            String rawIdentifier,
            String purpose,
            String submittedCode,
            Long userId
    ) {
        OtpVerification otp = otpVerificationRepository
                .findLockedTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(normalizedIdentifier, purpose)
                .orElseGet(() -> otpVerificationRepository
                        .findLockedTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(rawIdentifier, purpose)
                        .orElse(null));

        if (otp == null) {
            return OtpCheckResult.rejected("No verification code was requested for this account. Please click 'Send OTP'.");
        }
        if (otp.isVerified()) {
            return OtpCheckResult.rejected("This verification code has already been used. Please request a new code.");
        }
        if (otp.isExpired()) {
            return OtpCheckResult.rejected("This verification code has expired. Please request a fresh OTP.");
        }
        if (otp.getAttempts() >= MAX_ATTEMPTS) {
            return OtpCheckResult.rejected("Too many incorrect attempts. This code is invalidated. Please request a new OTP.");
        }

        if (!otpHashService.verifyOtp(otp.getIdentifier(), otp.getPurpose(), submittedCode, otp.getOtpCode())) {
            int nextAttempts = otp.getAttempts() + 1;
            otp.setAttempts(nextAttempts);
            otpVerificationRepository.save(otp);
            int remaining = Math.max(0, MAX_ATTEMPTS - nextAttempts);
            return OtpCheckResult.invalidCode(remaining);
        }

        otp.setVerified(true);
        otpVerificationRepository.save(otp);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("Account not found."));
        if (user.getFailedLoginAttmeps() > 0) {
            user.setFailedLoginAttmeps(0);
            userRepository.save(user);
        }

        return OtpCheckResult.success();
    }

    public record OtpCheckResult(boolean valid, int remainingAttempts, String errorMessage) {
        static OtpCheckResult success() {
            return new OtpCheckResult(true, 0, null);
        }

        static OtpCheckResult invalidCode(int remainingAttempts) {
            return new OtpCheckResult(false, remainingAttempts,
                    "Invalid verification code. " + remainingAttempts + " attempts remaining.");
        }

        static OtpCheckResult rejected(String errorMessage) {
            return new OtpCheckResult(false, 0, errorMessage);
        }
    }
}
