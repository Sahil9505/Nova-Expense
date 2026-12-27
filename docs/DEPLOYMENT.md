# Nova Deployment Guide (Vercel + Render + Neon)

Target topology:
- **Frontend:** Vercel (static Vite React SPA)
- **Backend:** Render Web Service (Docker, `render.yaml`)
- **Database:** Neon Free PostgreSQL

---

## 1. Database Setup (Neon Free)

1. Create a Neon project and database (e.g. `nova`).
2. Copy the PostgreSQL host, database name, username, and password.
3. Format the JDBC URL for Spring Boot:
   ```text
   jdbc:postgresql://<neon-host>/<db>?sslmode=require
   ```
4. On first boot, Flyway (`V1` through `V9`) runs automatically and Hibernate validates the schema (`ddl-auto=validate`).
5. `application-prod.yml` sets `spring.datasource.hikari.minimum-idle: 0` and `management.health.db.enabled: false` so Neon Free can scale to zero when idle.

---

## 2. Backend Deployment (Render)

[render.yaml](file:///Users/sahilsharma/Downloads/Engineering/Github/Nova/render.yaml) configures a Docker Web Service using `docker/backend.Dockerfile` (which includes `tesseract-ocr` and `tesseract-ocr-eng`) and listens on Render's `$PORT` (`server.port: ${PORT:8080}`).

### Render Environment Variables

| Variable | Value / Notes |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` (set in `render.yaml`) |
| `DATABASE_URL` | `jdbc:postgresql://<neon-host>/<db>?sslmode=require` |
| `DB_USERNAME` | Neon database user |
| `DB_PASSWORD` | Neon database password |
| `JWT_SECRET` | Random secret, **at least 32 characters** (app refuses to start in `prod` otherwise) |
| `NOVA_CORS_ALLOWED_ORIGINS` | Your Vercel URL, e.g. `https://nova-finance.vercel.app` (no trailing slash) |
| `NOVA_RECEIPT_DIR` | `/data/receipts` |
| `OPENROUTER_API_KEY` | Optional — Copilot degrades to fallback message if omitted |
| `OPENROUTER_MODEL` | `openrouter/free` |

### Health Check
- Render health check path: `/api/health` (configured in `render.yaml`). It returns `200 OK` without querying PostgreSQL, so Neon stays asleep when idle.

> **Note on Render Free vs Starter Disk:** Render's Free tier does not include a persistent disk, so uploaded receipt files in `/data/receipts` reset on container redeploy/restart. Attach a Render Persistent Disk mounted at `/data/receipts` on a paid plan for persistent receipt storage.

---

## 3. Frontend Deployment (Vercel)

1. Import the repository in Vercel and set **Root Directory** to `frontend`.
2. Build settings:
   - **Build Command:** `npm run build`
   - **Output Directory:** `dist`
3. Set environment variable:
   - `VITE_API_BASE_URL` = `https://<your-render-service>.onrender.com`
4. [frontend/vercel.json](file:///Users/sahilsharma/Downloads/Engineering/Github/Nova/frontend/vercel.json) rewrites `/(.*)` to `/index.html` so refreshing any route works cleanly.

> **Important:** After Vercel gives you the production URL, set `NOVA_CORS_ALLOWED_ORIGINS` on Render to that exact `https://...` URL (and redeploy Render if needed).

---

## 4. Backups & Rollback

### Backups
Run [scripts/backup.sh](file:///Users/sahilsharma/Downloads/Engineering/Github/Nova/scripts/backup.sh) against Neon:
```bash
DATABASE_URL="postgres://<user>:<pass>@<neon-host>/<db>?sslmode=require" ./scripts/backup.sh
```

### Rollback
- **Frontend (Vercel):** Deployments → select previous healthy deployment → **Promote to Production**.
- **Backend (Render):** Events / Deploys → click **Rollback to this deploy** on the previous healthy build.
- **Database (Neon):** Flyway migrations are forward-only. Use Neon's point-in-time branch restore or `pg_restore` from a `pg_dump` backup.
