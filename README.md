# Nivora — Secure Multi-Tenant E-Commerce Platform

![Java](https://img.shields.io/badge/Java-21-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.3-6DB33F) ![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F) ![React](https://img.shields.io/badge/React-19-61DAFB) ![MySQL](https://img.shields.io/badge/MySQL-8.0%2B-4479A1) ![JWT](https://img.shields.io/badge/Auth-JWT-black) ![Docker](https://img.shields.io/badge/Docker-Multi--Stage-2496ED) ![Maven](https://img.shields.io/badge/Build-Maven-C71A36)

Nivora is a production-hardened, multi-tenant e-commerce marketplace featuring Role-Based Access Control (RBAC) across `CUSTOMER`, `VENDOR`, and `ADMIN` portals, JWT authentication with password-change token revocation, HMAC-SHA256 email OTP login, Flyway database migrations, Docker containerization, Brevo HTTPS / SMTP transactional email delivery, and a React + Vite storefront SPA.

> **Deployment Readiness:** Production-ready for Render (Docker backend), Vercel (React/Vite SPA), TiDB Cloud / MySQL 8.0+, and Brevo HTTPS email delivery; see [DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md) for deployment and secret management procedures.

---

## System Architecture

```mermaid
flowchart TD
    A[React + Vite SPA] -->|HTTPS / REST + JWT| B[Spring Security & AuthRateLimitFilter]
    B -->|JWT + tokenVersion validation| C[REST Controllers]
    C --> D[Transactional Services]
    D --> E[Spring Data JPA & Flyway]
    E --> F[(MySQL 8.0+ / TiDB Cloud)]
    D --> G[EmailTransport]
    G -->|APP_MAIL_PROVIDER=brevo| H[Brevo HTTPS API]
    G -->|APP_MAIL_PROVIDER=smtp| I[Gmail SMTP]
```

---

## Table of Contents

1. [Architecture & Roles](#1-architecture--roles)
2. [Technology Stack](#2-technology-stack)
3. [Repository Structure](#3-repository-structure)
4. [Prerequisites](#4-prerequisites)
5. [Quick Start — Local Development](#5-quick-start--local-development)
6. [Docker & Compose Integration Stack](#6-docker--compose-integration-stack)
7. [Environment Configuration](#7-environment-configuration)
8. [Database Schema & Flyway Migrations](#8-database-schema--flyway-migrations)
9. [Security & Authentication Model](#9-security--authentication-model)
10. [Email Transport & Production Mail Notes](#10-email-transport--production-mail-notes)
11. [Backend REST API Overview](#11-backend-rest-api-overview)
12. [Frontend Build & SPA Hosting](#12-frontend-build--spa-hosting)
13. [Testing & Verification Summary](#13-testing--verification-summary)
14. [Known Limitations & Intentional Scope Boundaries](#14-known-limitations--intentional-scope-boundaries)
15. [Production Deployment Reference](#15-production-deployment-reference)
16. [Troubleshooting](#16-troubleshooting)

---

## 1. Architecture & Roles

Nivora enforces strict multi-tenant and role boundaries across backend controllers, service ownership checks, and frontend route guards (`ProtectedRoute`):

- **`CUSTOMER`** — Self-registers via `/api/auth/register`, browses active catalog/inventory, manages persistent shopping cart, places orders with transactional inventory locking, views personal orders, and changes password (immediately invalidating prior JWTs).
- **`VENDOR`** — Registers via `/api/vendors/register` in `PENDING` state and cannot access seller features until approved by an `ADMIN`. Once `APPROVED`, manages only its own products and inventory levels (`VendorProductController`, `VendorInventoryController`) and store profile.
- **`ADMIN`** — Approves or rejects pending vendor applications, enables/disables customer accounts, creates/toggles marketplace categories, and audits orders.

---

## 2. Technology Stack

| Layer | Technology / Version |
|---|---|
| **Backend Runtime** | Java `21`, Spring Boot `4.1.3`, Embedded Tomcat `11.0.29` |
| **Security & Auth** | Spring Security, JJWT (`io.jsonwebtoken`) `0.12.6`, BCrypt password hashing, HMAC-SHA256 OTP storage |
| **Persistence & Migrations** | Spring Data JPA / Hibernate, MySQL `8.0+`, Flyway (`spring-boot-starter-flyway` + `flyway-mysql`) |
| **Observability** | Spring Boot Actuator (`/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`) |
| **Frontend SPA** | React `^19.2.8`, Vite `^8.4.1`, React Router DOM `^7.18.7`, Axios `^1.20.0`, Lucide Icons `^1.47.0` |
| **Linting & Build** | Maven (`pom.xml`), `oxlint` (`^1.81.0`) |
| **Containers** | Multi-stage `Dockerfile` (`maven:3.9.11-eclipse-temurin-21` -> `eclipse-temurin:21-jre-alpine` non-root `nivora` user) & `docker-compose.yml` |

---

## 3. Repository Structure

```text
secure-ecommerce/
├── Dockerfile                          # Multi-stage non-root Alpine JRE 21 build
├── .dockerignore
├── docker-compose.yml                  # Isolated MySQL 8 + Backend stack (host ports 3307 / 8080)
├── .env.example                        # Backend environment template (dev / prod)
├── .env.docker.example                 # Docker Compose environment template
├── DEPLOYMENT_GUIDE.md                 # Cloud deployment, secret rotation, HTTP/SMTP mail & rollback runbook
├── DATABASE_MIGRATION_GUIDE.md         # Fresh install vs pre-Stage-B schema upgrade guide
├── pom.xml                             # Maven build (Spring Boot 4.1.3, Tomcat 11.0.29)
├── src/
│   ├── main/java/com/ecommerce/
│   │   ├── config/                     # SecurityConfig (CORS/RBAC), ProductionConfigValidator, EmailTransport
│   │   ├── controller/                 # Auth, Customer, Cart, Order, Product, Category, Inventory, Vendor, Admin controllers
│   │   ├── dto/                        # Request & response DTOs
│   │   ├── entity/                     # JPA entities (User, Vendor, Category, Product, Inventory, Cart, Order, OtpVerification, etc.)
│   │   ├── exception/                  # GlobalExceptionHandler & structured ErrorResponse
│   │   ├── repository/                 # Spring Data JPA repositories with locking/fetch queries
│   │   ├── security/                   # JwtService, JwtAuthenticationFilter, AuthRateLimitFilter, CustomUserDetailsService
│   │   └── service/                    # Business logic & transactional inventory/OTP services
│   ├── main/resources/
│   │   ├── application.properties      # Base defaults & upload/rate-limit settings
│   │   ├── application-dev.properties  # Local development profile
│   │   ├── application-prod.properties # Strict production profile (validate-only Hibernate + Flyway)
│   │   └── db/migration/               # Flyway V1__ .. V4__ SQL migrations
│   └── test/                           # Unit, MockMvc, security, Actuator & MySQL integration tests
├── e2e/                                # Reproducible Playwright-Core browser + Docker Compose resilience suite
└── frontend/
    ├── package.json
    ├── vite.config.js
    ├── .env.example                    # Frontend VITE_API_BASE_URL template
    ├── vercel.json                     # Vercel SPA rewrite + security headers
    ├── public/_redirects               # Static SPA fallback rule (Netlify / Cloudflare Pages compatible)
    └── src/                            # Pages, layouts, contexts, API clients & components
```

---

## 4. Prerequisites

- **JDK 21** and **Maven** (`mvn`) for backend compilation and tests
- **Node.js (v20+ / v22 LTS)** and **npm** for frontend tooling
- **MySQL 8.0+** (or **Docker Desktop** with Docker Compose v2 for isolated containerized MySQL and backend)

---

## 5. Quick Start — Local Development

### Backend (`dev` profile)

1. Copy `.env.example` to `.env` (gitignored) and provide local credentials plus two **separate** 256-bit Base64 secrets (`JWT_SECRET` and `OTP_SECRET`).
   ```bash
   # Generate distinct 32-byte Base64 secrets:
   openssl rand -base64 32
   openssl rand -base64 32
   ```
2. Create an empty local MySQL database matching `DB_URL` (e.g., `secure_ecommerce`). Flyway creates all tables cleanly on startup (`V1`–`V4`).
3. Start the backend with `dev` profile env variables loaded:
   ```bash
   mvn spring-boot:run
   ```
   Backend health check: `GET http://localhost:8080/actuator/health`

### Frontend (`dev` server)

1. Copy `frontend/.env.example` to `frontend/.env` (`VITE_API_BASE_URL=http://localhost:8080`).
2. Install dependencies and start Vite:
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
   Open `http://localhost:5173`.

---

## 6. Docker & Compose Integration Stack

`docker-compose.yml` launches an isolated MySQL 8 container (`nivora-mysql-local` on `127.0.0.1:3307` -> `3306`) and the production-profile Spring Boot container (`nivora-backend-local` on `127.0.0.1:8080` -> `8080`), never connecting to any host MySQL on port `3306`.

1. Copy `.env.docker.example` to `.env.docker` (gitignored) and fill strong random values for `DB_USERNAME`, `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `JWT_SECRET`, `OTP_SECRET`, and mail settings.
2. Start the stack:
   ```bash
   docker compose --env-file .env.docker up -d --build
   ```
3. Verify readiness:
   ```bash
   curl -i http://127.0.0.1:8080/actuator/health/readiness
   ```
4. Tear down cleanly (append `-v` to wipe ephemeral test DB volumes):
   ```bash
   docker compose --env-file .env.docker down
   ```

---

## 7. Environment Configuration

Under `SPRING_PROFILES_ACTIVE=prod`, `ProductionConfigValidator` fails startup immediately if required variables are missing or insecure:

| Variable | Purpose | Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active profile (`dev` / `prod`) | `prod` enforces `spring.jpa.hibernate.ddl-auto=validate`, `spring.flyway.validate-on-migrate=true`, and hides stacktraces/details |
| `PORT` | Backend HTTP port | Defaults to `8080` |
| `DB_URL` | JDBC MySQL connection string | Production should enable TLS (`useSSL=true&requireSSL=true` or platform equivalent) |
| `DB_USERNAME`, `DB_PASSWORD` | Database credentials | Use a least-privilege application account in production |
| `JWT_SECRET`, `OTP_SECRET` | Base64 256-bit+ signing keys | Must be strong, randomly generated, and distinct from each other |
| `JWT_EXPIRATION` | Access token TTL in ms | Default `3600000` (1 hour) |
| `FRONTEND_URL` | Explicit comma-separated CORS origins | Wildcard `*` is rejected by startup validation |
| `APP_FRONTEND_URL` | Primary storefront URL for email links | Defaults to `FRONTEND_URL` if unset |
| `APP_MAIL_PROVIDER` | Email transport selector (`smtp` / `brevo`) | Defaults to `smtp` locally; set `brevo` for Render Free / PaaS HTTPS delivery |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP transport credentials | Validated at startup when `APP_MAIL_PROVIDER=smtp`; optional when `APP_MAIL_PROVIDER=brevo` |
| `BREVO_API_KEY`, `BREVO_API_ENDPOINT` | Brevo HTTPS email credentials | Required when `APP_MAIL_PROVIDER=brevo`; defaults to `https://api.brevo.com/v3/smtp/email` |
| `MAIL_FROM`, `MAIL_FROM_NAME` | Sender address and display name | Required in `prod` (`MAIL_FROM` must be a Brevo-verified sender when using `brevo`; falls back to `MAIL_USERNAME` for SMTP) |
| `JAVA_TOOL_OPTIONS` | JVM container memory tuning | Defaults in `Dockerfile` to `-XX:MaxRAMPercentage=55.0 -XX:ReservedCodeCacheSize=64m -Xss256k`; overridable at runtime for 512 MB hosts |
| `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE` | HikariCP pool bounds (`prod`) | Defaults `10` / `2`; recommended `5` / `1` on free-tier cloud MySQL |
| `AUTH_RATE_LIMIT_PER_MIN` | Per-IP window cap on auth/OTP routes | Default `30` requests/min (bounded in-memory bucket) |
| `FORWARD_HEADERS_STRATEGY` | Proxy IP header handling | Default `none` (ignores spoofable `X-Forwarded-For`); set `framework` only behind trusted proxies |
| `VITE_API_BASE_URL` | Frontend build-time backend origin | Set in hosting provider before `npm run build` |

---

## 8. Database Schema & Flyway Migrations

Schema evolution is strictly managed in `src/main/resources/db/migration/`:

- **`V1__baseline_schema.sql`** — Baseline tables (`users`, `vendors`, `categories`, `products`, `inventory`, `carts`, `cart_items`, `orders`, `order_items`, `payments`, `otp_verifications`).
- **`V2__stage_b_otp_hash_and_token_version.sql`** — Expands `otp_verifications.otp_code` to `VARCHAR(64)`, adds `users.token_version` (`INT NOT NULL DEFAULT 0`), and invalidates/scrubs pre-existing short OTP codes.
- **`V3__production_indexes.sql`** — Adds production lookup/join indexes.
- **`V4__enforce_irreversible_otp_invalidation.sql`** — Replaces any legacy, verified, expired, or locked OTP digests with an irreversible non-hex sentinel (`INVALIDATED_OTP_SENTINEL_000000000000000000000000000000000000000`).

> **Upgrading a pre-Stage-B database?** Follow [DATABASE_MIGRATION_GUIDE.md](./DATABASE_MIGRATION_GUIDE.md) to back up your database and baseline `V1` before running `V2`–`V4`. Never let `spring.jpa.hibernate.ddl-auto=update` run against production.

---

## 9. Security & Authentication Model

- **JWT & Token Revocation:** Access tokens (`AuthResponse.accessToken`) carry `userId`, `role`, and `tokenVersion`. Changing password increments `token_version` in `users`; `JwtAuthenticationFilter` rejects any token with an older `tokenVersion`, disabled account, or locked account with HTTP `401`.
- **OTP Hardening:** 6-digit OTPs are generated with `SecureRandom`, stored solely as keyed HMAC-SHA256 hex digests (`OtpHashService`), enforced against `OTP_SECRET` (separate from `JWT_SECRET`), capped at maximum attempts with atomic updates, guarded against replay, and rate-limited (`429`).
- **Transport & Rate Limiting:** `AuthRateLimitFilter` canonicalizes paths (stripping duplicate slashes, trailing slashes, `;matrix` parameters, and `.`/`..` segments) and rate-limits `POST` requests to `/api/auth/login`, `/api/auth/register`, `/api/vendors/register`, and `/api/auth/otp/**` with `Retry-After` responses (`429`), bounded key tracking (`10,000` entries), and safe IP resolution (`request.getRemoteAddr()` unless `FORWARD_HEADERS_STRATEGY=framework`).
- **XSS / Sensitive Data Hygiene:** `HttpOnly` cookie session storage was not added in Phase 1; frontend stores the JWT in `localStorage` and guards error output without leaking stacktraces or secrets. Masked identifiers are used in authentication logs.

---

## 10. Email Transport & Production Mail Notes

- Email delivery uses the conditional `EmailTransport` abstraction:
  - **Local Development (`APP_MAIL_PROVIDER=smtp`, default):** `SmtpEmailTransport` (`spring-boot-starter-mail`) with explicit connection/read/write timeouts (`5000ms` default).
  - **Cloud / Render Free (`APP_MAIL_PROVIDER=brevo`):** `BrevoEmailTransport` dispatches transactional emails over HTTPS (`POST https://api.brevo.com/v3/smtp/email` on port `443`), avoiding outbound SMTP port blocks (`25`/`465`/`587`).
- `ProductionConfigValidator` enforces `MAIL_USERNAME` / `MAIL_PASSWORD` only when `SmtpEmailTransport` is active, and enforces valid `BREVO_API_KEY` + verified `MAIL_FROM` when `BrevoEmailTransport` is active. See [DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md).

---

## 11. Backend REST API Overview

| Domain | Controller Base Path | Primary Endpoints | Access |
|---|---|---|---|
| **Health** | `/actuator/health` | `GET /actuator/health`, `/liveness`, `/readiness` | Public (`show-details=never` in `prod`) |
| **Authentication** | `/api/auth` | `POST /register`, `POST /login`, `POST /otp/send`, `POST /otp/verify-login` | Public (rate-limited) |
| **User** | `/api/user` | `GET /me` | Authenticated |
| **Customer** | `/api/customer` | `PUT /change-password` | `CUSTOMER` |
| **Cart** | `/api/cart` | `GET`, `POST /add`, `PUT /update/{itemId}`, `DELETE /remove/{itemId}`, `DELETE /clear` | `CUSTOMER` |
| **Orders** | `/api/customer/orders` | `POST`, `GET`, `GET /{orderId}` | `CUSTOMER` (owner-scoped) |
| **Catalog** | `/api/products`, `/api/categories`, `/api/inventory` | `GET /api/products/**`, `GET /api/categories/**`, `GET /api/inventory/product/{productId}` | Public |
| **Vendor Registration** | `/api/vendors` | `POST /register` | Public (rate-limited) |
| **Vendor Products** | `/api/vendor/products` | `POST`, `GET`, `GET /{productId}`, `PUT /{productId}`, `PUT /{productId}/activate`, `/deactivate` | `VENDOR` (owner-scoped) |
| **Vendor Inventory** | `/api/vendor/inventory` | `GET /{productId}`, `PUT /{productId}`, `PUT /{productId}/increase`, `PUT /{productId}/decrease`, `GET /low-stock` | `VENDOR` (owner-scoped) |
| **Vendor Profile** | `/api/vendor` | `GET /profile`, `PUT /profile`, `PUT /change-password` | `VENDOR` |
| **Admin Vendors** | `/api/admin/vendors` | `GET`, `GET /pending`, `GET /{vendorId}`, `PUT /{vendorId}/approve`, `PUT /{vendorId}/reject` | `ADMIN` |
| **Admin Categories** | `/api/admin/categories` | `GET`, `POST`, `PUT /{id}`, `PUT /{id}/activate`, `PUT /{id}/deactivate` | `ADMIN` |
| **Admin Customers & Orders** | `/api/admin`, `/api/admin/orders` | `GET /customers`, `GET /customers/{customerId}`, `PUT .../enable\|disable`, `GET /orders`, `GET/PUT /profile`, `PUT /change-password` | `ADMIN` |

---

## 12. Frontend Build & SPA Hosting

- Production bundle output is configured via `frontend/vite.config.js` (`dist/`), chunked cleanly (`index`, `react-vendor`, `ui-vendor`).
- Static hosts serving SPAs must rewrite unknown non-asset routes to `/index.html`:
  - **Vercel:** [frontend/vercel.json](./frontend/vercel.json)
  - **Netlify / Cloudflare Pages:** [frontend/public/_redirects](./frontend/public/_redirects)
- Build locally with production backend URL:
  ```bash
  cd frontend
  VITE_API_BASE_URL=https://api.example.com npm run build
  ```

---

## 13. Testing & Verification Summary

All verification runs below executed locally against isolated test databases and containers (never touching existing local `secure_ecommerce` data or cloud infrastructure):

- **Backend Test Suite (`mvn -o compile test-compile surefire:test` against isolated `secure_ecommerce_test` MySQL 8):**
  - **Result:** `56` run, `0` failures, `0` errors, `1` skipped (`RealEmailSendTest`, intentionally disabled unless live mail test variables are configured explicitly).
- **Frontend Dependency Audit (`npm audit` & `npm audit --omit=dev`):**
  - **Result:** `0` vulnerabilities across `101` total packages (`38` production dependencies).
- **Frontend Lint, Build & HTTPS Bundle Check (`oxlint`, `vite build`):**
  - **Result:** `0` errors (`56` non-blocking lint warnings across `74` files), clean production build, `0` leaked backend secret patterns or dev origin strings in `dist/assets/*.js`.
- **Container & Dependency Vulnerability Scans (Unfiltered & Filtered):**
  - **Final Backend Image (`eclipse-temurin:21-jre-alpine` + `apk upgrade --no-cache`, Spring Boot `4.1.3`, Tomcat `11.0.29`):**
    - *Trivy `0.77.0` (`trivy-db:2`, `UpdatedAt: 2026-12-06T13:05:18Z`, unfiltered OS packages):* **`0`** total vulnerabilities (`0` fixed, `0` unfixed across Alpine `3.24.4`). *(Trivy Java DB download failed upstream with HTTP/2 `PROTOCOL_ERROR`; Java dependency scanning covered by Anchore Grype.)*
    - *Anchore Grype `0.122.1` (`Syft v1.57.2`, Schema `v6.1.10`, `Built: 2026-12-06T06:20:04Z`, OS + Java/Maven JARs):* **`0`** fixable vulnerabilities (`--only-fixed`); **`38`** total unfiltered unfixed/unknown-fix advisories (`1` Critical `CVE-2026-133325` in `tomcat-embed-core@11.0.29` with no upstream fix yet released, `4` High in Alpine `sqlite-libs@3.53.4-r0`, `21` Medium, `12` Low across Alpine packages with no upstream fix available).
  - **Local Compose `mysql:8.0` Dev Image (unfiltered Oracle Linux `9.7` cached tag, local Compose only):**
    - *Trivy `0.77.0` OS:* **`307`** upstream-fixed advisories (`122` High, `182` Medium, `3` Low; `0` unfixed).
    - *Anchore Grype `0.122.1` Full:* **`152`** upstream-fixed advisories (`3` Critical in `cryptography@46.0.5`, `certifi@2026.2.25`, `ca-certificates@2025.2.80`; `51` High, `91` Medium, `7` Low). Production must use managed TLS MySQL 8.0+ or a freshly patched vendor tag.
- **Reproducible Headless Chrome E2E Suite ([e2e/README.md](./e2e/README.md)):**
  - Run `cd e2e && npm install && npm run e2e` (uses isolated Docker Compose MySQL `13307` and backend `18085`, ephemeral secrets, synthetic data, and automatic cleanup).
  - **Browser E2E Result:** **`15 / 15` PASS** (including `21 / 21` responsive checks at `320`, `360`, `390`, `414`, `768`, `1024`, `1440 px` with `0px` horizontal overflow), `0` unexpected console errors, `0` page errors, `0` HTTP `5xx` responses.
  - **Runtime Resilience Verified:** Captured genuine graceful shutdown (`Commencing graceful shutdown` -> `Graceful shutdown complete` -> `HikariPool-1 - Shutdown completed`), DB outage `503` -> recovery `200` on `/actuator/health/readiness`, and full order persistence across both backend and MySQL container restarts (`POST /api/auth/login -> 200`, `GET /api/customer/orders -> 200`).
- **Flyway Migration & V4 Preservation Verification:**
  - Verified pre-Stage-B `V1` schema upgrade -> manual `V1` baseline -> `V2`–`V4`: expired, locked, already-verified, and legacy short OTP rows replaced with `INVALIDATED_OTP_SENTINEL_*` (`64` chars), while active Stage-B+ 64-char HMAC OTP rows (`verified=0`, `attempts=0`, future expiry) remained preserved untouched.

---

## 14. Known Limitations & Intentional Scope Boundaries

1. **`localStorage`-Backed Frontend Features:** Customer shipping addresses, wishlist items, product reviews, return/exchange requests, and the order invoice preview modal (`emailService.js`) currently persist in browser `localStorage` rather than backend database tables.
2. **Client-Side Token Storage:** JWT tokens are stored in `localStorage` rather than `HttpOnly` cookies (kept compatible with the existing React/Axios frontend; strict CSP and XSS hygiene should accompany cloud hosting).
3. **Email-Only OTP:** Live SMS OTP delivery is not implemented; OTP authentication uses email (`OtpServiceImpl`).
4. **Vendor Lifecycle Notifications:** Vendor approval and rejection endpoints do not currently dispatch automated email notifications.
5. **Single-Instance Rate Limiting:** `AuthRateLimitFilter` uses bounded in-memory sliding windows per instance rather than a shared Redis store or edge WAF; multi-replica production deployments should enforce edge/WAF rate limiting or replace with distributed storage.
6. **Live SMTP & Cloud Deployment Deferred:** Real external SMTP dispatch (`RealEmailSendTest`) and cloud provisioning belong to Phase 2.

---

## 15. Production Deployment Reference

- Full deployment architecture, secret generation/rotation, least-privilege MySQL user creation, HTTP email provider setup, CORS configuration, and rollback runbook: [DEPLOYMENT_GUIDE.md](./DEPLOYMENT_GUIDE.md)
- Pre-existing schema upgrade and rollback runbook: [DATABASE_MIGRATION_GUIDE.md](./DATABASE_MIGRATION_GUIDE.md)

---

## 16. Troubleshooting

- **`ProductionConfigValidator` fails at startup (`Mandatory production configuration missing`)**: Verify `JWT_SECRET`, `OTP_SECRET` (distinct Base64 strings), `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, explicit `FRONTEND_URL` (no `*`), and mail credentials (`MAIL_USERNAME`/`MAIL_PASSWORD` when `SmtpEmailTransport` is active).
- **MySQL `Access denied` in Docker Compose**: If `DB_PASSWORD` in `.env.docker` changed after an earlier container run, MySQL reuses the old credentials inside the `nivora_mysql_data` volume. Run `docker compose down -v` on ephemeral dev stacks before restarting.
- **CORS blocked in browser**: Ensure `FRONTEND_URL` matches the exact protocol, host, and port of the deployed frontend origin (no trailing slash).
- **Flyway fails on pre-Stage-B database (`Found non-empty schema without schema history table`)**: Follow the manual `V1` baseline procedure in [DATABASE_MIGRATION_GUIDE.md](./DATABASE_MIGRATION_GUIDE.md) after backing up the database.
- **JDK 21 Maven Surefire Mockito warning/failure**: Ensure ByteBuddy agent is passed cleanly when running outside standard plugins if Mockito self-attach is restricted (`-DargLine=-javaagent:<path-to-byte-buddy-agent.jar>`).

---

## Contributions & Author

Suggestions and improvements are welcome. Open an issue or submit a pull request with a clear description.

**Author:** **Meemansa Sakhla** — GitHub: [meemansa-web](https://github.com/meemansa-web)
