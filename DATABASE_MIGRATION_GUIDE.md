# Nivora Database Backup and Migration Guide

> [!CAUTION]
> **Do NOT execute any migration, restore, or schema change against the live `secure_ecommerce` database without first completing a verified backup and testing the restore procedure.**
> MySQL DDL statements (`ALTER TABLE`, `CREATE INDEX`, `DROP`) cause implicit commits and are **not transactional or automatically reversible**.

---

## 1. Migration Overview

Nivora uses **Flyway** (`classpath:db/migration`) with `spring.flyway.baseline-on-migrate=false` and Hibernate `spring.jpa.hibernate.ddl-auto=validate` in production.

| Migration | Purpose |
|---|---|
| `V1__baseline_schema.sql` | Pre-Stage-B baseline schema (`users`, `vendors`, `categories`, `products`, `inventory`, `otp_verifications`, `carts`, `cart_items`, `orders`, `order_items`, `payments`). Used for fresh installations. |
| `V2__stage_b_otp_hash_and_token_version.sql` | Widens `otp_verifications.otp_code` to `VARCHAR(64)`, invalidates unverified legacy OTPs (`attempts = 5`), hashes legacy rows, and adds `users.token_version INT NOT NULL DEFAULT 0`. |
| `V3__production_indexes.sql` | Adds secondary indexes `idx_vendors_status`, `idx_products_active`, and `idx_orders_created_at`. |
| `V4__enforce_irreversible_otp_invalidation.sql` | Overwrites any remaining legacy, verified, locked (`attempts >= 5`), or expired OTP values with a fixed non-secret-derived 64-char sentinel (`INVALIDATED_OTP_SENTINEL_...`) so no derivable pre-Stage-B hashes remain on disk without modifying `V2`'s checksum. |

---

## 2. Pre-Migration Schema Inspection (`secure_ecommerce`)

Inspect the current schema and check for legacy plaintext OTP rows before scheduling maintenance:

```sql
SHOW TABLES;
SHOW CREATE TABLE users\G
SHOW CREATE TABLE otp_verifications\G

SELECT COUNT(*) AS total_otps,
       SUM(CASE WHEN CHAR_LENGTH(otp_code) < 64 THEN 1 ELSE 0 END) AS legacy_plaintext_otps
FROM otp_verifications;

SELECT COUNT(*) AS total_users FROM users;
```

Confirm whether `users.token_version` or `flyway_schema_history` already exists:

```sql
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = 'secure_ecommerce'
  AND TABLE_NAME IN ('users', 'otp_verifications')
  AND COLUMN_NAME IN ('token_version', 'otp_code');

SHOW TABLES LIKE 'flyway_schema_history';
```

---

## 3. Secure Backup Commands (Outside Git Workspace)

Store backups in a secure directory **outside** the Git repository (never commit `.sql`, `.sql.gz`, or `.dump` files):

### Windows (PowerShell + `mysqldump`)
Prompt securely for the password (do not pass `-pPASSWORD` directly on the command line):

```powershell
$backupDir = "D:\Backups\nivora"
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd_HHmmss"
$backupFile = Join-Path $backupDir "secure_ecommerce_pre_stage_b_$timestamp.sql"

$secPwd = Read-Host -Prompt "Enter MySQL username password" -AsSecureString
$env:MYSQL_PWD = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
    [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secPwd)
)

mysqldump -h 127.0.0.1 -P 3306 -u root `
  --single-transaction --routines --triggers --events --hex-blob `
  --set-gtid-purged=OFF secure_ecommerce > $backupFile

$env:MYSQL_PWD = $null
Get-FileHash $backupFile -Algorithm SHA256 | Format-List
```

### Linux / macOS (`mysqldump` with `.my.cnf`)
Create a temporary `0600` credentials file so secrets do not appear in shell history or `ps`:

```bash
chmod 600 ~/.nivora_backup.cnf
mysqldump --defaults-extra-file=~/.nivora_backup.cnf \
  --single-transaction --routines --triggers --events --hex-blob \
  secure_ecommerce | gzip -c > ~/nivora_backups/secure_ecommerce_$(date +%Y%m%d_%H%M%S).sql.gz
sha256sum ~/nivora_backups/secure_ecommerce_*.sql.gz
```

---

## 4. Backup Verification and Restore Drill

Always verify that your backup restores cleanly into an isolated scratch schema before upgrading:

```powershell
# Load MYSQL_PWD securely as above, then:
mysql -h 127.0.0.1 -P 3306 -u root -e "CREATE DATABASE IF NOT EXISTS secure_ecommerce_restore_verify CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
Get-Content $backupFile -Raw | mysql -h 127.0.0.1 -P 3306 -u root secure_ecommerce_restore_verify
mysql -h 127.0.0.1 -P 3306 -u root -e "USE secure_ecommerce_restore_verify; SHOW TABLES; SELECT COUNT(*) FROM users; SELECT COUNT(*) FROM orders;"
# Clean up verification scratch DB after checking:
mysql -h 127.0.0.1 -P 3306 -u root -e "DROP DATABASE secure_ecommerce_restore_verify;"
```

---

## 5. Flyway Migration Prerequisites & Maintenance Window

1. **Maintenance window:** Stop all running Nivora backend instances before migrating `secure_ecommerce` so no writes occur while `ALTER TABLE` locks metadata or scrubs legacy OTP rows.
2. **Do not enable `spring.flyway.baseline-on-migrate=true` blindly.**
3. **Choose the correct path:**
   - **Fresh empty database:** Simply start the backend with `SPRING_PROFILES_ACTIVE=prod` against the empty database. Flyway executes `V1` -> `V2` -> `V3` automatically.
   - **Existing pre-Stage-B database (`secure_ecommerce` without `token_version` and without `flyway_schema_history`):**
     1. Confirm your verified backup from Section 3 & 4 is complete.
     2. Confirm pre-Stage-B schema matches `V1` (no `token_version` column on `users`).
     3. Explicitly record baseline version `1` (instead of running `CREATE TABLE` again) by creating/baselining `flyway_schema_history` via Flyway CLI (`flyway -url=... -user=... -password=... baseline -baselineVersion=1`), or `mvn flyway:baseline -Dflyway.baselineVersion=1` pointed strictly at the backed-up target database.
     4. Start the Spring Boot backend with `SPRING_PROFILES_ACTIVE=prod` (or run `flyway migrate`) so Flyway applies `V2__stage_b_otp_hash_and_token_version.sql` and `V3__production_indexes.sql`, followed by Hibernate `ddl-auto=validate`.

---

## 6. Expected Schema Changes During Upgrade (`V2` + `V3`)

1. `otp_verifications.otp_code` modified from `VARCHAR(6)`/`VARCHAR(10)` to `VARCHAR(64) NOT NULL`.
2. Any existing rows in `otp_verifications` with `CHAR_LENGTH(otp_code) < 64`, `verified = TRUE`, `attempts >= 5`, or `expiry_time < NOW()` are invalidated (`attempts = 5` if unverified) and overwritten by `V4` with a fixed non-secret-derived 64-char sentinel (`INVALIDATED_OTP_SENTINEL_000000000000000000000000000000000000000`) so zero plaintext or derivable pre-Stage-B OTP hashes remain on disk.
3. `users.token_version` added as `INT NOT NULL DEFAULT 0`. All existing active JWTs before migration should be rotated or invalidated cleanly.
4. Indexes created: `idx_vendors_status`, `idx_products_active`, `idx_orders_created_at`.

---

## 7. Post-Migration Startup Verification

After migration and starting the backend with `SPRING_PROFILES_ACTIVE=prod`:

```sql
SELECT installed_rank, version, description, type, success
FROM flyway_schema_history
ORDER BY installed_rank;

SELECT COUNT(*) AS remaining_plaintext_otps
FROM otp_verifications
WHERE CHAR_LENGTH(otp_code) < 64;
```

Check application readiness:

```bash
curl -f http://127.0.0.1:8080/actuator/health/readiness
# Expected HTTP 200: {"status":"UP"}
```

---

## 8. Recovery and Rollback Procedure

Because MySQL DDL statements (`ALTER TABLE`, `CREATE INDEX`) and plaintext OTP scrubbing (`V2`) cannot be rolled back inside a transaction:

1. Immediately stop the backend application.
2. Restore the verified pre-migration dump into `secure_ecommerce` (or swap to your snapshot/point-in-time recovery volume):
   ```powershell
   mysql -h 127.0.0.1 -P 3306 -u root -e "DROP DATABASE secure_ecommerce; CREATE DATABASE secure_ecommerce CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
   Get-Content $backupFile -Raw | mysql -h 127.0.0.1 -P 3306 -u root secure_ecommerce
   ```
3. Redeploy the previous application artifact that matches the restored schema before reopening traffic.
