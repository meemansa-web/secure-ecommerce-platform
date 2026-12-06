-- Stage D V4 Corrective Migration: Irreversible OTP Invalidation Sentinel
-- Target: MySQL 8.0+
-- Preserves V2 checksum unchanged while ensuring no legacy plaintext OTPs, locked/expired OTPs,
-- or previously V2 SHA-256-hashed OTPs remain derivable/recoverable on disk.
-- Replaces such rows with a fixed non-secret-derived 64-char non-hex sentinel that fails HMAC-SHA256 verification.

UPDATE otp_verifications
SET attempts = CASE WHEN verified = FALSE THEN 5 ELSE attempts END,
    otp_code = 'INVALIDATED_OTP_SENTINEL_000000000000000000000000000000000000000'
WHERE CHAR_LENGTH(otp_code) < 64
   OR verified = TRUE
   OR attempts >= 5
   OR expiry_time < NOW();
