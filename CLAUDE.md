# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Shared shopping lists for households (couples, families). Monorepo: `backend/` Spring Boot API (:8080),
`frontend/` React PWA (:5173), `infra/` docker-compose with Postgres 17 + Keycloak 26 (:8180).

## Commands

Prerequisites: Docker, JDK 21, Node 22. The shell's default Node may be older — use the version in
`frontend/.nvmrc` (`nvm use` in `frontend/`, or prefix `PATH=~/.nvm/versions/node/v22.23.1/bin:$PATH`).

```bash
docker compose -f infra/docker-compose.yml up -d     # Postgres + Keycloak (imports realm on first start)
docker compose -f infra/docker-compose.yml down -v   # reset ALL local data (needed after editing realm-export.json)
infra/keycloak/add-backend-client.sh                 # update an existing realm for in-app login/registration, keeps data

cd backend
./gradlew bootRun                                    # API on :8080
./gradlew test                                       # unit tests (src/test): fast, no Docker (report: build/reports/jacoco/test/html)
./gradlew check                                      # unit tests + their JaCoCo gate: lines >= 90%; never runs service tests
./gradlew serviceTest                                # service tests (src/serviceTest) + their own 90% gate; only when invoked
                                                     #   explicitly — Testcontainers, Docker must be running
./gradlew test --tests 'com.shoppinglist.list.ListServiceTest'
./gradlew serviceTest --tests '*ListControllerIntegrationTest.createsRenamesAndDeletesLists'

cd frontend
npm run dev                                          # Vite on :5173 (strictPort)
npm run build                                        # tsc -b type-check + vite build (also the "test" gate)
npm run lint                                         # oxlint
```

The frontend has no unit tests; `npm run build && npm run lint` is the check.

CI/CD: `.github/workflows/` — `ci.yml` unit tests + builds on push/PR; `service-tests.yml` runs `serviceTest` automatically
(`workflow_run`) after CI passes for a push to `main`; `images.yml` (manual, requires CI and Service tests) pushes images to GHCR;
`deploy.yml` (manual) deploys to a chosen GitHub environment's Kubernetes via `deploy/deploy.sh`. Each manual step runs `.github/scripts/wait-for-run.sh`
(`gh run list`, matching the commit or a run title containing it — Service tests runs are titled
`Service tests for <sha>` because `workflow_run` runs on main's head): it waits while the previous workflow is running
(or, with `WAIT_FOR_START`, not yet started) for the same commit, then requires success. Setup, variables and secrets: `deploy/README.md`.
Versioning: frontend and backend share `major.minor.update`; `VERSION` (repo root) holds major.minor, and Images
(`.github/scripts/next-version.sh`) assigns the update number from the `v*` git tags and tags the commit. It reaches
the builds as `-PappVersion` (backend, `/actuator/info`) and `VITE_APP_VERSION` (frontend, account menu); other
builds are `<major.minor>.0-dev`. Images are tagged `<version>` and `sha-<short commit>`; Deploy deploys a version.
The backend jar is named `app.jar` (`backend/Dockerfile` relies on it); Kubernetes probes use
`/actuator/health/liveness|readiness`, permitted anonymously in `SecurityConfig`.

Dev logins (Keycloak realm `shopping-list`): `alice`/`alice`, `bob`/`bob`; Keycloak admin `admin`/`admin`.
Keycloak only imports `infra/keycloak/realm-export.json` when the realm doesn't exist yet.

## Architecture

### Auth and access control
- In-app login (F-26): `pages/LoginPage.tsx` → `POST /api/auth/login` (`auth/AuthController`) →
  `auth/KeycloakTokenClient` does a password grant as the confidential client `shopping-list-backend`
  (secret `app.keycloak.client-secret` / `KEYCLOAK_CLIENT_SECRET`). The backend returns plain Keycloak tokens;
  `/api/auth/refresh` renews and `/api/auth/logout` revokes. `/api/auth/**` and `/api/live` are the only
  unauthenticated API paths. Password reset links to Keycloak's hosted page via the public client
  `shopping-list-web` (kept only for that).
- In-app registration (F-29): `pages/RegisterPage.tsx` (shown by `LoginPage`, same URL) → `POST /api/auth/register`
  → `auth/KeycloakAdminClient` creates the user via the Keycloak Admin REST API as the service account of
  `shopping-list-backend` (`realm-management` → `manage-users`), then signs in as above. Keycloak's hosted
  registration is off (`registrationAllowed: false`).
- The backend is a JWT resource server (`config/SecurityConfig.java`): tokens must carry audience
  `shopping-list-api` (audience mapper on both Keycloak clients) and realm role `user` for `/api/**`;
  realm roles are mapped to `ROLE_*` authorities.
- Keycloak answers *who you are*; household membership lives in the app DB, not in Keycloak groups.
- Every controller resolves the caller via `CurrentUserService.syncFromToken(jwt)`, which upserts the
  local `app_user` mirror from the token (`sub`, `name`, `email`) so domain tables can reference users.
- Membership rules are enforced in services: non-members get **404** (indistinguishable from missing —
  see `HouseholdService.requireMembership` and `ListService.requireList`), owner-only actions get **403**.
- Frontend session: `auth/session.ts` keeps `{accessToken, refreshToken, expiresAt, user}` in localStorage
  (key `session`, so the installed PWA knows who you are offline), refreshes shortly before expiry, syncs
  across tabs, and signs out when the backend rejects the refresh token. `useSession()` reads it; `App.tsx`
  renders `LoginPage` in place of any route while signed out, so you stay on the same URL. `api/client.ts`
  retries once after a refresh on 401. Errors come back as RFC 9457 problem details and surface as
  `ApiError` with the server's `detail` message.

### Data model conventions (designed for the planned offline sync)
- Lists and items use **client-generated UUIDs**; writes are idempotent `PUT` upserts, so retries are safe.
- Deletes are **soft** (`deleted` flag, tombstones). A deleted item is never revived.
- Every insert/update gets a global `version` from a Postgres sequence via the `bump_version()` trigger
  (`V1__init.sql`) — never set it in Java. Because the version is DB-generated, saving a new entity
  INSERTs immediately: fully populate it before `save()` (see `ListService.saveItem`).
- Schema changes go through Flyway migrations; Hibernate runs with `ddl-auto: validate`.
- Spring Boot 4 uses **Jackson 3** (`tools.jackson.*`); request records use boxed types for optional
  fields (Jackson 3 rejects a missing primitive).

### Live updates (WebSocket, F-23)
End-to-end path, spanning several files:
1. `ListService` publishes a `ListEvent` (sealed: `ItemSaved`, `ItemDeleted`, `ItemsCleared`,
   `ListRenamed`, `ListDeleted`) for every write; `HouseholdService` publishes `MembershipEnded` on
   leave/remove.
2. `live/LiveListHandler` receives them via `@TransactionalEventListener` (after commit only) and pushes
   JSON to every socket subscribed to that list; `MembershipEnded` closes the user's sockets.
3. Client connects to `/api/live` and sends `{"type":"subscribe","token","listId"}` as the first message
   (browsers can't set headers on a WebSocket, so the handshake path is `permitAll` and the handler
   validates the token with the same `JwtDecoder`). Close codes: 4000 bad message, 4001 bad/expired
   token (client reconnects), 4004 no access (client stops).
4. `frontend/src/api/live.ts` (`watchList`) handles reconnect with backoff and calls `onSync` after every
   (re)subscribe so the page reloads to catch up; `pages/ListPage.tsx` merges events into state.

When adding a new list/item write: publish an event in the service, map it in `LiveListHandler.onListEvent`,
add it to the `LiveEvent` union in `live.ts`, and handle it in `ListPage`'s switch.
Connections are held in memory — this only works with a single backend instance.

### Frontend
- No state library: pages fetch through `src/api/*.ts` and keep state locally. `ListPage` is optimistic —
  apply locally, save in the background, resync on failure. `mergeItem` ignores server copies older
  than the local `version`; `deletedIds` stops late saves from reviving deleted items.
- `src/db/db.ts` (Dexie/IndexedDB local-first store with outbox) is defined but **not wired into the UI**
  yet (F-20); sync endpoints (`/api/sync`, outbox push) are still planned.
- Per-environment settings come from `src/config.ts`, never `import.meta.env` directly: images read
  `window.APP_CONFIG` from `/config.js`, which the container's nginx renders from its env (`API_URL`,
  `OIDC_AUTHORITY`, `OIDC_CLIENT_ID`; `nginx.conf.template`), so one image serves every environment. The dev
  server serves an empty `/config.js`, falling back to `VITE_*` in `.env.development`. Empty `apiUrl` = same origin.
- Design system: CSS custom-property tokens in `src/index.css` (light + dark), shared UI in
  `src/components/` (inline SVG `Icon` set, `Avatar`, `Menu`, loading/empty/error `States`). System fonts
  only and no icon/font dependencies, so the installed PWA renders identically offline.
  `src/App.css` and `src/assets/*` are unused Vite leftovers.

### Tests
- Two independent layers, each its own Gradle source set, task and 90% line-coverage gate; follow
  `.claude/skills/mandatory-testing-standards`. `test`/`check`/`build` never run the service tests; CI runs `build`, and `service-tests.yml` runs
  `serviceTest` on `main` once CI has passed.
  - `src/test` (`./gradlew test`, gated by `check`): unit tests named `*Test` — JUnit 5 +
    `@ExtendWith(MockitoExtension.class)` + AssertJ, no Spring context, no database (services, controllers called
    directly, `LiveListHandler` with mocked sockets, entities, Keycloak clients). The gate leaves out wiring-only
    `BackendApplication`, `SecurityConfig` and `WebSocketConfig`.
  - `src/serviceTest` (`./gradlew serviceTest`): everything that needs PostgreSQL, named `*IntegrationTest`. Each class
    `extends TestcontainersBase` (singleton `postgres:17-alpine` container + `@DynamicPropertySource`, Flyway migrates
    it): service tests (`@SpringBootTest`, real services, not `@Transactional`, so rows are committed and read back with
    `JdbcTemplate`), repository tests (`@DataJpaTest` + `@AutoConfigureTestDatabase(replace = NONE)`, rolled back) and
    the MockMvc/WebSocket controller tests. The gate leaves out the Keycloak HTTP clients (mocked here). The database is
    shared across classes: use fresh random ids per test.
- `TestUser` (serviceTest) creates a random-id user per test; `user.token()` injects a JWT via MockMvc's `jwt()`.
- Auth tests: `KeycloakTokenClientTest` and `KeycloakAdminClientTest` fake Keycloak with `MockRestServiceServer`
  (real Keycloak error bodies); `AuthControllerIntegrationTest` mocks both clients with `@MockitoBean`.
- WebSocket integration tests (`live/LiveListHandlerIntegrationTest`) run on a random port and replace the `JwtDecoder` with a fake
  that accepts tokens of the form `valid:<user id>`, since MockMvc's `jwt()` doesn't apply to sockets.

## Feature tracking

`docs/FEATURES.md` tracks status by ID. When work starts or finishes, update the status emoji, add new
features with the next free ID (never reuse IDs), and keep the Summary counts in sync with the tables.
Also update the README's "Design notes" when an architectural decision changes.
