# Nivora Production Deployment Guide

> [!IMPORTANT]
> **Phase 1 Pre-Deployment Readiness Documentation** — This guide describes platform-independent deployment prerequisites, configuration, database migration, email transport wiring, and verification steps. Do **not** deploy directly without completing backups, credential rotation, and staging verification.

---

## 1. Deployment Architecture Overview

Nivora splits cleanly into two independently scalable tiers backed by managed MySQL 8.0+:

1. **Backend API (`Dockerfile`, Java 21 / Spring Boot 4.1.3):** Containerized REST API exposing stateless JWT authentication, role-based access control (`CUSTOMER`, `VENDOR`, `ADMIN`), Flyway schema migrations, and Actuator liveness/readiness probes.
2. **Frontend SPA (`frontend/`, React 19 / Vite 8.4):** Static bundle hosted on any SPA-capable static host (Vercel via `frontend/vercel.json`, Netlify/Cloudflare/Render via `frontend/public/_redirects`), communicating exclusively via `VITE_API_BASE_URL`.
3. **Managed MySQL 8.0+:** External TLS-enabled MySQL instance with Hibernate `ddl-auto=validate` and Flyway (`baseline-on-migrate=false`). *(Do not deploy the locally cached `mysql:8.0` Compose image directly to production; unfiltered scans report `152` Grype / `307` Trivy OS upstream-fixed advisories on that local image tag.)*

---

## 2. Backend Environment Variables (Placeholders Only)

Set all secrets through your platform secret manager (never commit `.env` or `.env.docker`):

| Variable | Required in `prod` | Description | Example Placeholder |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Yes | Active Spring profile | `prod` |
| `PORT` | Yes (default `8080`) | HTTP listen port | `8080` |
| `DB_URL` | Yes | MySQL JDBC URL with TLS (`useSSL=true`) | `jdbc:mysql://<host>:3306/<db>?useSSL=true&requireSSL=true` |
| `DB_USERNAME` | Yes | Least-privilege app DB user | `<app_db_user>` |
| `DB_PASSWORD` | Yes | App DB password | `<strong_db_password>` |
| `JWT_SECRET` | Yes | Base64 256-bit+ key (`openssl rand -base64 32`) | `<base64_256bit_jwt_secret>` |
| `JWT_EXPIRATION` | No (default `3600000`) | Access token TTL in ms | `3600000` |
| `OTP_SECRET` | Yes | Separate Base64 256-bit+ key for OTP HMAC-SHA256 | `<separate_base64_256bit_otp_secret>` |
| `FRONTEND_URL` | Yes | Comma-separated explicit CORS origins (no `*`) | `https://shop.example.com` |
| `APP_FRONTEND_URL` | Yes | Primary frontend origin used in email CTA links | `https://shop.example.com` |
| `FORWARD_HEADERS_STRATEGY` | No (default `none`) | Set to `framework` or `native` **only** behind a trusted reverse proxy/load balancer | `none` |
| `AUTH_RATE_LIMIT_PER_MIN` | No (default `30`) | Per-instance sliding-window POST limit per IP per auth endpoint | `30` |
| `APP_MAIL_PROVIDER` | No (default `smtp`) | Mail transport selector: `smtp` (local) or `brevo` (Render Free / HTTPS) | `brevo` |
| `MAIL_HOST` / `MAIL_PORT` | SMTP only | Outbound SMTP host & port (`587` STARTTLS) | `smtp.gmail.com` / `587` |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | SMTP only | SMTP authentication credentials (required only when `APP_MAIL_PROVIDER=smtp`) | `<smtp_user>` / `<smtp_secret>` |
| `BREVO_API_KEY` / `BREVO_API_ENDPOINT` | Brevo HTTPS only | Brevo Transactional Email v3 API key & endpoint (required when `APP_MAIL_PROVIDER=brevo`) | `<brevo_api_key>` / `https://api.brevo.com/v3/smtp/email` |
| `MAIL_FROM` / `MAIL_FROM_NAME` | Yes | Verified transactional sender identity (falls back to `MAIL_USERNAME` only in SMTP mode) | `noreply@example.com` / `Nivora` |
| `MAIL_CONNECTION_TIMEOUT` / `MAIL_TIMEOUT` / `MAIL_WRITE_TIMEOUT` | No (default `5000`) | Explicit SMTP timeouts in milliseconds | `5000` |
| `JAVA_TOOL_OPTIONS` | No (Dockerfile default) | JVM container memory flags; defaults to `-XX:MaxRAMPercentage=55.0 -XX:ReservedCodeCacheSize=64m -Xss256k` | `-XX:+UseContainerSupport -XX:MaxRAMPercentage=55.0 -XX:ReservedCodeCacheSize=64m -Xss256k -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom` |
| `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE` | No (`10` / `2`) | HikariCP pool bounds (`5` / `1` recommended for Render Free / free MySQL tiers) | `5` / `1` |
| `DB_CONNECTION_TIMEOUT` / `DB_VALIDATION_TIMEOUT` | No (`30000` / `5000`) | HikariCP connection & validation timeouts in ms | `30000` / `5000` |
| `MAX_FILE_SIZE` / `MAX_REQUEST_SIZE` / `MAX_FORM_POST_SIZE` | No (`5MB` / `10MB` / `2MB`) | HTTP & multipart payload bounds | `5MB` / `10MB` / `2MB` |

---

## 3. Least-Privilege Database User Setup

Never connect the runtime application as `root`. Create a dedicated least-privilege MySQL user scoped solely to the target application database:

```sql
-- Example for local/managed MySQL (never execute automatically against production without review):
CREATE DATABASE IF NOT EXISTS nivora_prod CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'nivora_app'@'%' IDENTIFIED BY '<strong_random_password>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP
  ON nivora_prod.* TO 'nivora_app'@'%';
FLUSH PRIVILEGES;
```

> [!NOTE]
> `CREATE`, `ALTER`, `INDEX`, `REFERENCES`, and `DROP` are needed only if Flyway executes DDL as `nivora_app`. In stricter production setups, use an admin/migration user solely during release migrations and restrict the runtime `nivora_app` account to `SELECT, INSERT, UPDATE, DELETE`.

---

## 4. Credential Rotation Checklist

Prior commits in Git history (`c9129e7`, `ce0000c`, `135d349`, `b5575b9` before Stage A `0d0b3cf`) included default development database/JWT/SMTP credentials. Before deploying to production:

1. **MySQL:** Use distinct credentials for local dev, isolated tests, Docker Compose, and production (`nivora_app` vs `root`). Never reuse any historical DB password.
2. **JWT_SECRET:** Generate a fresh 256-bit Base64 secret (`openssl rand -base64 32`). Rotating invalidates all active sessions cleanly.
3. **OTP_SECRET:** Generate an **independent** 256-bit Base64 secret distinct from `JWT_SECRET` (`OtpHashService` refuses identical keys).
4. **SMTP / Mail Secret:** Keep the previously exposed Gmail App Password revoked; inject the replacement secret exclusively at runtime via `MAIL_PASSWORD`.
5. **Cloud Secrets:** Store secrets only in platform secret vaults (GitHub Actions Secrets, Railway/Render Env Vars, AWS Secrets Manager) — never commit `.env` or `.env.docker`.

---

## 5. Email Delivery Configuration (SMTP Local & Brevo HTTPS Production)

### Conditional Transport Selection
- **Local Development (`APP_MAIL_PROVIDER=smtp`, default):** `SmtpEmailTransport` (`@ConditionalOnProperty(name = "app.mail.provider", havingValue = "smtp", matchIfMissing = true)`) delegates to `JavaMailSender` with explicit `mail.smtp.starttls.enable=true`, `mail.smtp.starttls.required=true`, `connectiontimeout`, `timeout`, and `writetimeout` (`5000 ms` defaults).
- **Render Free / Cloud HTTPS (`APP_MAIL_PROVIDER=brevo`):** `BrevoEmailTransport` (`@ConditionalOnProperty(name = "app.mail.provider", havingValue = "brevo")`) dispatches transactional email (OTP codes, welcome emails, order confirmations, and any future password-reset mailers using `EmailTransport`) over HTTPS (`POST https://api.brevo.com/v3/smtp/email` on port `443`), bypassing outbound SMTP port blocks (`25`, `465`, `587`).
- **`ProductionConfigValidator`** inspects the active `EmailTransport` bean at startup under `@Profile("prod")`:
  - When `SmtpEmailTransport` is active, it enforces non-blank `MAIL_USERNAME` and `MAIL_PASSWORD`.
  - When `BrevoEmailTransport` is active, SMTP credentials may be omitted and `ProductionConfigValidator` enforces `BrevoEmailTransport.isConfigured()` (non-placeholder `BREVO_API_KEY`, non-placeholder `MAIL_FROM`, and a valid `https://` `BREVO_API_ENDPOINT`).

### Controlled Manual Live OTP Email Test Procedure
To verify SMTP credentials in a controlled manual run without modifying tracked files:
1. Ensure local test DB (`secure_ecommerce_test`) or Docker stack is running with temporary test accounts only.
2. Load `.env.test` in PowerShell, temporarily set `MAIL_USERNAME`, `MAIL_PASSWORD`, `TEST_LIVE_EMAIL_ENABLED=true`, and `TEST_RECIPIENT_EMAIL=<your_controlled_inbox>` in the current shell process only (never write secrets into code or `.properties`).
3. Run the single gated test:
   `mvn -o test "-Dtest=RealEmailSendTest" "-DargLine=-javaagent:<path-to-byte-buddy-agent.jar>"`
4. Clear `MAIL_PASSWORD` from the shell immediately (`$env:MAIL_PASSWORD = $null`).

---

## 6. Database Initialization & Existing Schema Migration

See [DATABASE_MIGRATION_GUIDE.md](DATABASE_MIGRATION_GUIDE.md) for full inspection, `mysqldump`, restore testing, explicit `V1` baselining, and MySQL DDL non-transactional rollback procedures.

- **Fresh empty database:** Start backend with `SPRING_PROFILES_ACTIVE=prod`; Flyway runs `V1 -> V2 -> V3 -> V4`, and Hibernate `ddl-auto=validate` validates the resulting schema.
- **Existing pre-Stage-B database:** Back up first -> restore-test -> run explicit `V1` baseline -> start backend (`V2 -> V3 -> V4`).

---

## 7. Frontend Hosting Configuration

1. Build static assets with production API origin configured at build time:
   ```bash
   cd frontend
   VITE_API_BASE_URL=https://api.example.com npm ci
   npm run build
   ```
   > Vite bakes `VITE_API_BASE_URL` into the static JS bundle at build time — rebuild whenever changing backend origins.
2. Configure SPA history fallback rewrites so direct visits or browser refreshes on nested routes (`/products/123`, `/customer/orders`, `/vendor/dashboard`, `/admin/dashboard`) serve `/index.html` cleanly:
   - **Vercel:** [frontend/vercel.json](frontend/vercel.json) included (`rewrites` -> `/index.html`, immutable cache headers for `/assets/*`).
   - **Netlify / Cloudflare Pages / Render:** [frontend/public/_redirects](frontend/public/_redirects) included (`/* /index.html 200`).
3. Ensure backend `FRONTEND_URL` exactly matches the deployed frontend scheme + host (e.g., `https://shop.example.com`).

---

## 8. Health Checks, Rollback & Post-Deployment Verification

### Health Probes
Only `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness` are publicly accessible (`show-details=never`, `show-components=never`):
- **Liveness:** `GET /actuator/health/liveness` -> HTTP `200 {"status":"UP"}`
- **Readiness (verifies DB connectivity):** `GET /actuator/health/readiness` -> HTTP `200 {"status":"UP"}` when MySQL is reachable, HTTP `503 {"status":"DOWN"}` when DB fails.
- Sensitive endpoints (`/actuator/env`, `/actuator/beans`, `/actuator/configprops`, `/actuator/mappings`) are disabled over HTTP and require `ADMIN` authentication in security rules.

### Rollback Procedure
1. **Application rollback:** Re-point traffic / redeploy the previous container tag or static frontend deployment.
2. **Database rollback:** Because MySQL DDL (`V1`–`V4`) and `V4` irreversible OTP invalidation cannot be transactionally rolled back, stop backend instances and restore from your pre-migration verified backup snapshot per [DATABASE_MIGRATION_GUIDE.md](DATABASE_MIGRATION_GUIDE.md).
3. **Post-deploy smoke checks:**
   - Verify `GET /actuator/health/readiness` returns HTTP `200 {"status":"UP"}`.
   - Verify `GET /api/products` returns catalog items and `GET /actuator/env` returns `401`.
   - Test SPA hard refresh on `/products` and `/login`, CORS preflight from `FRONTEND_URL`, and customer/vendor/admin login.
   - Or run the reproducible Playwright E2E suite locally against isolated Docker Compose (`cd e2e && npm install && npm run e2e`; see [e2e/README.md](e2e/README.md)).

### Live Email Status Notice
- **Local / Test:** Live external SMTP dispatch (`RealEmailSendTest`) remains disabled (`@Disabled`) by default so automated builds never trigger real external emails.
- **Production (`APP_MAIL_PROVIDER=brevo`):** Transactional emails (OTP verification, welcome, order confirmation, and future password-reset mailers calling `EmailTransport`) route through `BrevoEmailTransport` over HTTPS (`POST https://api.brevo.com/v3/smtp/email`) without needing SMTP ports or `MAIL_USERNAME` / `MAIL_PASSWORD`.

### Render Free Web Service (Docker, 512 MB RAM) Reference
- **JVM Memory:** `Dockerfile` sets `ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=55.0 -XX:ReservedCodeCacheSize=64m -Xss256k -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"` and `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`, keeping peak RSS (~`306 MiB` measured) comfortably inside Render's `512 MB` limit while allowing runtime overrides via the `JAVA_TOOL_OPTIONS` environment variable.
- **Database Pool & Headers:** Set `DB_POOL_MAX_SIZE=5`, `DB_POOL_MIN_IDLE=1`, and `FORWARD_HEADERS_STRATEGY=framework` on Render Free behind Render's TLS proxy.
- **Health Check Path:** `/actuator/health/readiness` (ensure `PORT=10000` matches Render's injected port).
