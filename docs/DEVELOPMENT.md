# Development Guide

How to run, test, and develop Nova locally. Docker PostgreSQL is the primary
local database; a native or hosted PostgreSQL instance still works.

---

## Prerequisites

- **Java 21** — Nova targets Java 21 specifically. Build and run tests with a
  JDK 21 toolchain. Running on newer JDKs (25/26) is not supported and may cause
  confusing test failures (for example with Mockito).
- Node.js 20+
- **Docker Desktop** for the primary local PostgreSQL database (optional if you
  point `DATABASE_URL` at a native or hosted PostgreSQL instance)

---

## Environment Configuration

Copy `.env.example` to `.env` and fill in the values. All variables are optional
and have local defaults.

| Variable | Used by | Default | Purpose |
| --- | --- | --- | --- |
| `DATABASE_URL` | Backend | `jdbc:postgresql://localhost:5433/nova` | PostgreSQL JDBC URL (Docker database) |
| `DB_USERNAME` | Backend | `nova` | DB user |
| `DB_PASSWORD` | Backend | `nova` | DB password |
| `SPRING_PROFILES_ACTIVE` | Backend | `local` | Active Spring profile |
| `NOVA_CORS_ALLOWED_ORIGINS` | Backend | `http://localhost:5173` | CORS allowlist |
| `JWT_SECRET` | Backend | local dev default | HS256 signing secret for access + refresh tokens |
| `JWT_ACCESS_TOKEN_MINUTES` | Backend | `15` | Access token lifetime (minutes) |
| `JWT_REFRESH_TOKEN_DAYS` | Backend | `30` | Refresh token lifetime (days) |
| `VITE_API_BASE_URL` | Frontend | `http://localhost:8080` | Backend API origin |

**Loading the variables:**

- **Backend (Spring Boot)** reads **OS environment variables**, not the `.env`
  file by itself. `make run` in `backend/` loads the root `.env` automatically
  and starts the Docker PostgreSQL container. With plain Maven or an IDE, export
  the variables first, e.g. `source .env`.
- **Frontend (Vite)** reads `.env` automatically from the `frontend/` directory
  (see `frontend/.env.example`). If omitted, it defaults to
  `http://localhost:8080`.

---

## Backend

```bash
cd backend

# Start Docker PostgreSQL (if needed), load ../.env, and run with live reload
make run

# Alternative against an already-running native/hosted database (export env first)
mvn spring-boot:run

# Or build and run the artifact
mvn clean package -DskipTests
java -jar target/nova-backend.jar
```

- Default port: **8080**
- Health: `GET /api/health`
- Docs: `http://localhost:8080/swagger-ui.html`
- Actuator: `http://localhost:8080/actuator/health`

### Profiles

| Profile | Datasource | Notes |
| --- | --- | --- |
| `local` | `DATABASE_URL` or Docker Postgres on `localhost:5433` | Default for development |
| `dev` | `DATABASE_URL` (required) | Shared environment |
| `prod` | `DATABASE_URL` (required) | Hardened actuator exposure |

Spring Boot reads `DATABASE_URL` directly, so a hosted Postgres (Neon/Supabase)
works without any local database or container.

### Testing

```bash
mvn test
```

Tests boot the Spring context against an in-memory H2 database and disable Flyway,
so they run fully offline. The health endpoint is covered by a context test.

### Auth & JWT

Nova uses stateless JWT auth. Access tokens are short-lived (default 15 minutes);
refresh tokens are longer-lived (default 30 days) and stored only as a SHA-256
hash. Tokens require a signing secret supplied via `JWT_SECRET` — always override
it in shared and production environments. A local-only default exists so
development works without configuration, but it must never be used beyond a
single machine.

### Testing auth

```bash
# Backend: register, login, refresh rotation, protected /me, profile, password change, logout
mvn test

# Frontend: type safety, lint, production build
npm run typecheck
npm run lint
npm run build
```

To exercise the flow manually against a running backend:

```bash
# Register
curl -s -X POST http://localhost:8080/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"you@example.com","password":"sup3rSecret!","fullName":"Ada"}'

# Login (copy accessToken / refreshToken from the response)
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"you@example.com","password":"sup3rSecret!"}'

# Call a protected route with the access token
curl -s http://localhost:8080/api/users/me \
  -H "Authorization: Bearer <accessToken>"
```

---

## Frontend

```bash
cd frontend
npm install
npm run dev      # http://localhost:5173
```

### Scripts

| Command | Description |
| --- | --- |
| `npm run dev` | Start Vite dev server |
| `npm run build` | Typecheck (`tsc --noEmit`) then production build |
| `npm run preview` | Preview the production build |
| `npm run lint` | ESLint |
| `npm run typecheck` | TypeScript typecheck only |

### Demo Data

With the `local` profile, `DemoDataSeeder` creates or updates three demo accounts
and seeds a rolling 12 calendar months of realistic finance data for each:
accounts, categories, ~300 transactions, budgets, goals, and contributions.
The default demo password is `NovaDemo@2026` for:

- `demo@nova.test` — Demo User
- `maya@nova.test` — Maya Patel
- `arjun@nova.test` — Arjun Mehta

Seeding is idempotent; set `NOVA_DEMO_DATA_ENABLED=false` to disable it.

### Mock Data

There is no static sample data in the frontend. The dashboard (and every finance
page) reads live data through TanStack Query hooks backed by the Nova backend:

- `useDashboardSummary()` → `GET /api/dashboard/summary`
- `useAccounts()` → `GET /api/accounts`
- `useCategories()` → `GET /api/categories`
- `useTransactions(query)` → `GET /api/transactions` (supports server-side filters)
- `useTransactions` also exposes `useTransaction(id)` for the edit form

Mutations (`useCreate*`, `useUpdate*`, `useDelete*`) invalidate the relevant query
keys so lists and the dashboard refresh automatically after a write.

---

## Docker (Optional)

Docker provides the **primary local PostgreSQL database**. The backend and
frontend run locally on the host; Docker runs only PostgreSQL.

- `docker-compose.infra.yml` — local-dev infrastructure (PostgreSQL on host port
  **5433**, named volume `nova_pgdata`, healthcheck). `make run` starts it
  automatically and loads the matching `DATABASE_URL` from `.env`.
- `docker-compose.yml` — deployment-oriented reference that builds full backend
  and frontend images (not used for local development).
- `docker/backend.Dockerfile`, `docker/frontend.Dockerfile` — optional full-stack images.

```bash
docker compose -f docker-compose.infra.yml up -d --wait
cd backend && make run
```

Port 5433 avoids colliding with a native PostgreSQL on 5432, and no existing
data is touched. Native or hosted PostgreSQL remains supported by overriding
`DATABASE_URL`. See **[docs/DOCKER.md](DOCKER.md)** for the full guide:
environment loading, connecting the backend, persistence, backup/restore, and
troubleshooting.

---

## Conventions

See `docs/NOVA_ARCHITECTURE_BIBLE.md` for the full standards: API envelope,
database rules, naming conventions, and the design system.
