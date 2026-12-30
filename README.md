# Shopping List

Shared shopping lists for couples and families. Everyone in a household can add, edit and tick off items on the same lists — online or offline.

| Layer    | Tech                                                                 |
|----------|----------------------------------------------------------------------|
| Backend  | Java 21, Spring Boot 4.2, Gradle (Kotlin DSL), Spring Data JPA, Flyway |
| Frontend | React 19, TypeScript, Vite, PWA (Workbox), Dexie (IndexedDB)         |
| Auth     | Keycloak 26 — in-app login through the backend (password grant), backend is a JWT resource server |
| Database | PostgreSQL 17                                                        |

## Layout

```
backend/    Spring Boot API              (http://localhost:8080)
frontend/   React PWA                    (http://localhost:5173)
infra/      docker-compose: Postgres + Keycloak (http://localhost:8180)
deploy/     Kubernetes manifests + deploy.sh (see deploy/README.md)
.github/    CI, image and deploy workflows
```

## Running locally

Prerequisites: Docker, JDK 21, Node 22 (`nvm use` in `frontend/`).

```bash
# 1. Postgres + Keycloak (imports the "shopping-list" realm on first start)
docker compose -f infra/docker-compose.yml up -d

# 2. Backend
cd backend && ./gradlew bootRun

# 3. Frontend
cd frontend && npm install && npm run dev
```

Open http://localhost:5173 and sign in.

### Dev logins

| What              | User    | Password |
|-------------------|---------|----------|
| App test user     | `alice` | `alice`  |
| App test user     | `bob`   | `bob`    |
| Keycloak admin    | `admin` | `admin`  |

"Create an account" on the login page opens the app's own sign-up form. "Forgot password?" opens Keycloak's
own page (password-reset emails need SMTP configured in the realm, which the dev realm doesn't have).

> Keycloak only imports `infra/keycloak/realm-export.json` when the realm does not exist yet.
> After changing it, reset with `docker compose -f infra/docker-compose.yml down -v` (wipes all local data).
> Setups created before the in-app login and registration (F-26, F-29) can instead run
> `infra/keycloak/add-backend-client.sh`, which adds the `shopping-list-backend` client and its user-creating
> service account, turns off Keycloak's hosted registration and turns on brute-force protection without touching data.

## Tests

```bash
cd backend && ./gradlew check       # unit tests + coverage gate (no Docker)
cd backend && ./gradlew serviceTest # service tests against PostgreSQL (Testcontainers — Docker must be running)
cd frontend && npm run build && npm run lint
```

## Feature tracking

See [docs/FEATURES.md](docs/FEATURES.md) for what's done, in progress and planned.

## Design notes

- **Authorization split** — Keycloak answers *who you are* (realm role `user` is required for `/api/**`).
  Household membership lives in the app database, not in Keycloak groups.
- **In-app login** — the login page posts credentials to `POST /api/auth/login`; the backend exchanges them with
  Keycloak (password grant, confidential client `shopping-list-backend`, secret via `KEYCLOAK_CLIENT_SECRET`) and
  returns ordinary Keycloak tokens, so the rest of the API validates them as before. `/api/auth/refresh` and
  `/api/auth/logout` renew and revoke them. The password grant can't run Keycloak's required actions, so password
  reset and e.g. email verification still use Keycloak's hosted pages.
  Keycloak's brute-force protection is on because the app now handles passwords.
- **In-app registration** — the sign-up form posts to `POST /api/auth/register`; the backend creates the user
  through the Keycloak Admin REST API, authenticating as the service account of `shopping-list-backend` (which
  holds only `realm-management`'s `manage-users`), then signs them in as above. New users get the realm's default
  roles, which include `user`. Keycloak's own registration page is turned off, so this is the only way in.
- **Delivery** — CI runs the backend unit tests and frontend lint/build on every push; after CI passes on `main`
  the Service tests workflow runs the backend tests against PostgreSQL, and once both have passed the manual Images workflow gives the commit a version and pushes images tagged with it (and `sha-<commit>`) to
  GHCR, and the manual Deploy workflow runs `deploy/deploy.sh <version>` (kustomize + `kubectl apply`). Each manual step waits while the previous one is still running
  for the same commit and refuses to run unless it succeeded. One ingress host serves `/api` from the backend and
  everything else from an nginx frontend image. The images hold no environment settings: one build goes to
  every GitHub environment, and the frontend container serves its URLs (`API_URL`, `OIDC_AUTHORITY`) from its
  environment as `/config.js`, read by the app at startup; without `API_URL` the app calls `/api` on its own host.
- **Versioning** — frontend and backend share one version `major.minor.update`: `VERSION` holds major.minor
  (changed by hand), and each Images run takes the next update number from the `v<major.minor>.*` git tags and
  tags the commit. Images are tagged with both the version and the commit; builds outside Images are `-dev`.
- **Local user mirror** — on each authenticated request the backend upserts `app_user` from the JWT
  (`sub`, `name`, `email`) so domain tables can reference users.
- **Offline-first sync** (planned):
  - lists/items use client-generated UUIDs and soft deletes (tombstones);
  - every insert/update gets a global `version` from a Postgres sequence (trigger in `V1__init.sql`);
  - clients pull `GET /api/sync?since={version}` and push queued ops from a local outbox (idempotent by `opId`);
  - conflicts are resolved last-write-wins per field;
- **Live updates** — the open list subscribes over a WebSocket at `/api/live` (token sent in the first
  message, since browsers can't set headers on a WebSocket). After each write commits, the backend pushes
  the change to everyone watching that list; clients reload after every (re)connect to catch up.
  Connections are held in memory, so with more than one backend instance a shared fan-out
  (e.g. Postgres `LISTEN/NOTIFY`) is needed.
