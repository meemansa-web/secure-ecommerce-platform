# Nivora Reproducible Browser E2E Suite

Automated headless Chrome Playwright verification suite exercising real UI registration, Admin vendor approval/rejection, category creation, Vendor product/inventory management, RBAC isolation, Customer checkout, JWT invalidation after password change, responsive viewport overflow checks (`320`–`1440 px`), graceful backend shutdown, backend/MySQL restart persistence, and database outage recovery.

## Prerequisites

- **Java 21** & **Maven (`mvn`)**
- **Node.js 20+ / npm**
- **Docker Desktop / Docker Compose v2**
- **Google Chrome, Chromium, or Microsoft Edge** installed locally (set `E2E_CHROME_PATH` if installed in a non-standard location)

## Isolation & Safety Guarantees

- Runs exclusively against an isolated Docker Compose MySQL 8 container (`nivora_e2e` database on configurable host port `DOCKER_MYSQL_PORT`, default `13307`) and isolated backend container (`DOCKER_BACKEND_PORT`, default `18085`).
- Generates ephemeral random passwords and 256-bit `JWT_SECRET` / `OTP_SECRET` values per run in a temporary gitignored `.env.e2e` file that is removed on exit.
- Never connects to local host MySQL (`3306` / `secure_ecommerce`), never dispatches external emails, and tears down its Docker network and volumes (`down -v`) on exit.

## Quick Run

```bash
cd e2e
npm install
npm run e2e
```

## Optional Environment Variables

| Variable | Default | Description |
|---|---|---|
| `DOCKER_MYSQL_PORT` | `13307` | Host port mapped to isolated MySQL container |
| `DOCKER_BACKEND_PORT` | `18085` | Host port mapped to isolated Spring Boot container |
| `E2E_FRONTEND_PORT` | `15173` | Local static SPA preview server port |
| `E2E_ADMIN_EMAIL` | `admin@nivora-e2e.local` | Synthetic admin email seeded for the E2E run |
| `E2E_ADMIN_PASS` | Random per run | Optional override for synthetic admin password |
| `E2E_CHROME_PATH` | Auto-detected | Path to local Chrome / Chromium / Edge binary |

## Running Standalone Playwright Script Against an Already-Running Stack

```bash
cd e2e
E2E_FRONTEND_URL=http://127.0.0.1:15173 \
E2E_BACKEND_URL=http://127.0.0.1:18085 \
E2E_ADMIN_EMAIL=admin@nivora-e2e.local \
E2E_ADMIN_PASS='<synthetic-admin-pass>' \
node run_e2e.mjs
```
