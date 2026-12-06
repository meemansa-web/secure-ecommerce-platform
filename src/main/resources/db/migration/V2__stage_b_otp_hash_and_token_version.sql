-- Stage B Security Migration: Protected OTP Storage & JWT Token Versioning
-- Target: MySQL 8.0+
-- IMPORTANT: Take a backup (mysqldump) before running against an existing database.
-- Do NOT run automatically against production/local DB without review.

-- 1. Widen otp_code column from VARCHAR(6) to VARCHAR(64) to store HMAC-SHA256 hex digests
ALTER TABLE otp_verifications
    MODIFY COLUMN otp_code VARCHAR(64) NOT NULL;

-- 2. Invalidate unverified legacy plaintext OTPs AND permanently scrub all legacy plaintext
--    OTP values (< 64 hex chars) by replacing them with non-reversible random SHA-256 digests
--    so no sensitive plaintext OTPs remain in the table.
UPDATE otp_verifications
SET attempts = CASE WHEN verified = FALSE THEN 5 ELSE attempts END,
    otp_code = SHA2(CONCAT('LEGACY_SCRUBBED:', id, ':', otp_code, ':', UUID()), 256)
WHERE CHAR_LENGTH(otp_code) < 64;

-- 3. Add token_version column to users so password changes invalidate prior JWTs
ALTER TABLE users
    ADD COLUMN token_version INT NOT NULL DEFAULT 0;
