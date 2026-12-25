# Docker Development Guide

Nova runs its **primary local database (PostgreSQL)** in Docker while the
Spring Boot backend and React frontend continue to run **locally** on the host.
This keeps the day-to-day workflow fast (hot reload, IDE debugging) while making
the database reproducible.

This is an **infrastructure-only** setup. The backend and frontend are **not**
containerized for local development. The existing `docker-compose.yml` remains a
deployment-oriented reference for building full application images.

---

## 1. What Docker runs

| Service | Image | Container | Host port | Purpose |
| --- | --- | --- | --- | --- |
| PostgreSQL | `postgres:18-alpine` | `nova-postgres` | `5433` | Nova's system of record |

The host port is **5433**, not 5432, so the container never collides with a
native PostgreSQL that is already listening on 5432. Change it with
`NOVA_DOCKER_DB_PORT` if 5433 is taken.

**Redis is intentionally not included.** Nova has no Redis (or any external
cache) integration: authentication is stateless JWT, sessions are not stored
server-side, and the copilot conversation history is a small in-memory map. Adding
Redis now would be unused infrastructure. The compose file is structured so a
cache service can be added later without touching the backend.

---

## 2. Prerequisites

- Docker Desktop for Mac (Apple Silicon / ARM64). Verify with:

  ```bash
  docker --version
  docker info >/dev/null && echo "Docker daemon running"
  ```

- The project's JDK 21 and Node.js 20+ for the host-run backend/frontend.

---

## 3. Docker PostgreSQL vs native PostgreSQL

Docker PostgreSQL is the **primary local database**:

- **Docker PostgreSQL** (default). The container runs on port `5433`, and
  `application-local.yml` defaults to `jdbc:postgresql://localhost:5433/nova`.
  `make run` starts the container automatically. This does **not** touch or
  migrate any existing native database.
- **Native PostgreSQL** (optional alternative). If you already have PostgreSQL
  running on `localhost:5432`, export
  `DATABASE_URL=jdbc:postgresql://localhost:5432/nova` before running Maven.

> **Data safety:** the Docker setup never deletes, copies, or migrates an
> existing native database. Moving existing data is a deliberate, manual step you
> perform yourself (see §8).

---

## 4. Environment configuration

Copy the template if you have not already (this creates `.env`; do not commit it):

```bash
cp .env.example .env
```

`.env` is git-ignored. Set at least the database variables (placeholders only in
the example — use your own values):

```dotenv
DB_USERNAME=nova
DB_PASSWORD=choose-a-local-password
NOVA_DOCKER_DB_PORT=5433
```

Docker Compose automatically reads `.env` from the project root for
interpolation, so the container uses `DB_USERNAME` / `DB_PASSWORD` and a database
named `nova`.

**Spring Boot does not read `.env` automatically.** Export the variables into
your shell before starting the backend (macOS / zsh or bash):

```bash
set -a
source .env
set +a
```

The default `.env.example` already points `DATABASE_URL` at the Docker
container (no `sslmode` for a local container):

```dotenv
DATABASE_URL=jdbc:postgresql://localhost:5433/nova
```

If you change `NOVA_DOCKER_DB_PORT`, update `DATABASE_URL` to the same port.

Never commit `.env`, and never paste real credentials into documentation or logs.

---

## 5. Start, stop, and inspect

All commands use the infra compose file explicitly so they cannot accidentally
start the deployment stack:

```bash
# Start PostgreSQL in the background and wait for health
docker compose -f docker-compose.infra.yml up -d --wait

# Check status and health
docker compose -f docker-compose.infra.yml ps

# Follow logs
docker compose -f docker-compose.infra.yml logs -f

# Restart just the database
docker compose -f docker-compose.infra.yml restart postgres

# Stop and remove the container (KEEPS the data volume)
docker compose -f docker-compose.infra.yml down

# Resource usage
docker stats
```

The `ps` output should show the container as `healthy` once the healthcheck
passes (a few seconds after start).

---

## 6. Run the backend against the Docker database

The simplest path starts the database, loads the root `.env`, pins Java 21, and
runs the backend:

```bash
cd backend
make run
```

Or do it manually:

```bash
set -a; source .env; set +a
docker compose -f docker-compose.infra.yml up -d --wait
cd backend
mvn spring-boot:run
```

Flyway runs the migrations in `backend/src/main/resources/db/migration`
(`V1`…`V7`) automatically on startup. Verify:

```bash
curl -s http://localhost:8080/api/health
```

To confirm the schema was created inside the container:

```bash
docker compose -f docker-compose.infra.yml exec postgres \
  psql -U "$DB_USERNAME" -d nova -c '\dt'
```

To switch to a native or hosted database, override `DATABASE_URL` to its JDBC
URL before starting the backend (the `local` profile otherwise defaults to the
Docker database on `localhost:5433`).

---

## 7. Persistence

Data is stored in the named volume **`nova_pgdata`**, not in the container
filesystem. Removing or recreating the container keeps the data.

```bash
# List volumes and find nova_pgdata
docker volume ls | grep nova_pgdata

# Inspect the volume
docker volume inspect nova_pgdata
```

- `docker compose -f docker-compose.infra.yml down` → container removed, **volume kept**.
- `docker compose -f docker-compose.infra.yml down -v` → container **and volume
  deleted**, i.e. **all database data is lost**. Do **not** use `-v` as routine
  cleanup.

---

## 8. Backup and restore

### Back up the Docker database

```bash
mkdir -p backups
docker compose -f docker-compose.infra.yml exec -T postgres \
  pg_dump -U "$DB_USERNAME" -d nova -Fc > "backups/nova_$(date +%Y%m%d_%H%M%S).dump"
```

### Restore into a test database (safe, non-destructive)

Restore into a **new** database rather than overwriting `nova`:

```bash
# Create a scratch database
docker compose -f docker-compose.infra.yml exec -T postgres \
  createdb -U "$DB_USERNAME" nova_restore_test

# Restore the dump into it
docker compose -f docker-compose.infra.yml exec -T postgres \
  pg_restore -U "$DB_USERNAME" -d nova_restore_test --no-owner < backups/<file>.dump

# Drop the scratch database when finished
docker compose -f docker-compose.infra.yml exec -T postgres \
  dropdb -U "$DB_USERNAME" nova_restore_test
```

### Migrating existing native data into Docker (manual, opt-in)

Only do this if you deliberately want to move native data into the container.
The native database is left untouched throughout.

```bash
# 1. Dump the native database
pg_dump -U nova -d nova -Fc > backups/native_nova.dump

# 2. Start the Docker database and restore into it
docker compose -f docker-compose.infra.yml up -d
docker compose -f docker-compose.infra.yml exec -T postgres \
  pg_restore -U "$DB_USERNAME" -d nova --no-owner < backups/native_nova.dump
```

Then point `DATABASE_URL` at `localhost:5433` as in §6. If anything looks wrong,
your native database is still intact — just switch back.

---

## 9. Apple Silicon and resource use

- The official `postgres:18-alpine` image is multi-arch; on an M1 Mac Docker
  pulls the `linux/arm64` variant automatically. No emulation.
- Only PostgreSQL runs in Docker, keeping disk and memory use small.
- Keep the `shm_size: 128mb` default; it is sufficient for development.
- Safe cleanup (does **not** touch project data volumes):

  ```bash
  docker system df                 # see disk usage
  docker image prune               # remove unused images (keeps volumes)
  docker builder prune             # remove build cache
  ```

  Do **not** run `docker volume prune` or `down -v` casually — those can delete
  the `nova_pgdata` volume and your data.

---

## 10. Troubleshooting

| Symptom | Cause / fix |
| --- | --- |
| `port is already allocated` on 5433 | Another service uses 5433. Set `NOVA_DOCKER_DB_PORT` to a free port in `.env`. |
| `DB_PASSWORD must be set` | `.env` is missing or `DB_PASSWORD` is empty. Copy `.env.example` and set it. |
| Backend connects to the wrong database | Ensure `.env` has `DATABASE_URL=jdbc:postgresql://localhost:5433/nova`, then run `cd backend && make run` (it loads `../.env`). |
| `SSL` connection error | Remove `?sslmode=require` for the local container URL. |
| Container unhealthy | Inspect logs: `docker compose -f docker-compose.infra.yml logs postgres`. |
| `docker info` fails | Docker Desktop is not running. Start it and wait for the daemon. |

---

## 11. Command cheat sheet

```bash
docker compose -f docker-compose.infra.yml up -d      # start
docker compose -f docker-compose.infra.yml ps         # status
docker compose -f docker-compose.infra.yml logs -f    # logs
docker compose -f docker-compose.infra.yml restart postgres
docker compose -f docker-compose.infra.yml down       # stop (keep data)
docker compose -f docker-compose.infra.yml config     # validate compose file
docker stats                                          # resource usage
```

Convenience wrappers are also available from the backend directory:

```bash
make -C backend infra-up      # start PostgreSQL
make -C backend infra-status  # health/status
make -C backend infra-logs    # follow logs
make -C backend infra-down    # stop (keep data)
make -C backend db-shell      # psql into the container
make -C backend db-backup     # write a timestamped dump to ./backups
```
