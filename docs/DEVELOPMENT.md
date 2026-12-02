# Development Guide

How to run, test, and develop Nova locally. **Docker is not required.**

---

## Prerequisites

- **Java 21** — Nova targets Java 21 specifically. Build and run tests with a
  JDK 21 toolchain. Running on newer JDKs (25/26) is not supported and may cause
  confusing test failures (for example with Mockito).
- Node.js 20+
- A reachable PostgreSQL database (Neon / Supabase free tier recommended)

---

## Environment Configuration

Copy `.env.example` to `.env` and fill in the values. All variables are optional
and have local defaults.

| Variable | Used by | Default | Purpose |
| --- | --- | --- | --- |
| `DATABASE_URL` | Backend | `jdbc:postgresql://localhost:5432/nova` | PostgreSQL JDBC URL |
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
  file. Export them before running, e.g. `source .env` (bash) or set them in your
  IDE run configuration. A local PostgreSQL needs no overrides thanks to the
  defaults in `application-local.yml`.
- **Frontend (Vite)** reads `.env` automatically from the `frontend/` directory
  (see `frontend/.env.example`). If omitted, it defaults to
  `http://localhost:8080`.

---

## Backend

```bash
cd backend

# Run with live reload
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
| `local` | `DATABASE_URL` or localhost Postgres | Default for development |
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

Nova does **not** require Docker. The backend and frontend always run locally;
Docker is an optional way to run **PostgreSQL only** for a reproducible database.

- `docker-compose.infra.yml` — local-dev infrastructure (PostgreSQL on host port
  **5433**, named volume `nova_pgdata`, healthcheck). This is the recommended
  Docker entry point for development.
- `docker-compose.yml` — deployment-oriented reference that builds full backend
  and frontend images (not used for local development).
- `docker/backend.Dockerfile`, `docker/frontend.Dockerfile` — optional images.

```bash
docker compose -f docker-compose.infra.yml up -d
# then export DATABASE_URL=jdbc:postgresql://localhost:5433/nova
```

Port 5433 avoids colliding with a native PostgreSQL on 5432, and no existing
data is touched. See **[docs/DOCKER.md](DOCKER.md)** for the full guide:
environment loading, connecting the backend, persistence, backup/restore, and
troubleshooting.

The standard quick start does not use Docker at all.

---

## Conventions

See `docs/NOVA_ARCHITECTURE_BIBLE.md` for the full standards: API envelope,
database rules, naming conventions, and the design system.
