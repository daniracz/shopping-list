# Feature Tracker

Track the development progress of the Shopping List app.

## Status legend

| Status     | Description                       |
|------------|-----------------------------------|
| ✅ Done    | Feature is complete and working   |
| 🚧 In progress | Feature is being developed      |
| 📋 Planned | Feature is planned but not started |
| 💡 Later   | Post-MVP feature, not planned yet |

## Summary

| Area                 | Done | In progress | Planned |
|----------------------|------|-------------|---------|
| Infrastructure & auth | 8    | 2           | 1       |
| Households           | 6    | 0           | 0       |
| Lists                | 2    | 0           | 0       |
| Items                | 6    | 0           | 0       |
| Sync & offline       | 1    | 2           | 3       |

## MVP features

### Infrastructure & auth

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| F-01 | Project scaffolding (Gradle backend, Vite React frontend, docker-compose) | ✅ Done |                              |
| F-02 | Keycloak realm with PKCE public client, self-registration, test users alice/bob | ✅ Done |                              |
| F-03 | Backend JWT resource server; realm role `user` required for /api/** | ✅ Done |                              |
| F-04 | Local user mirror: `GET /api/me` upserts app_user from token | ✅ Done |                              |
| F-05 | Database schema v1 via Flyway (users, households, memberships, invites, lists, items, change versions) | ✅ Done |                              |
| F-06 | Frontend sign-in / sign-out with react-oidc-context | ✅ Done | Superseded by F-26 |
| F-26 | In-app login page: frontend posts credentials to the backend, backend authenticates against Keycloak | ✅ Done | `/api/auth/*`, password grant via confidential client `shopping-list-backend`; password reset still opens Keycloak's page (registration moved in-app with F-29) |
| F-28 | Refresh token in an HttpOnly cookie; frontend re-authenticates seamlessly with it | 📋 Planned | Backend sets the refresh token as an `HttpOnly; Secure; SameSite` cookie scoped to `/api/auth` instead of returning it in the body; `/api/auth/refresh` and `/logout` read the cookie. Frontend stops keeping the refresh token in localStorage and renews the access token silently (on start, before expiry, after a 401) |
| F-29 | In-app registration: frontend renders its own sign-up page, backend creates the user in Keycloak | ✅ Done | `RegisterPage` → `POST /api/auth/register` → `KeycloakAdminClient` creates the user via the Admin REST API as the service account of `shopping-list-backend` (`manage-users`); the realm's default roles grant `user`; then signs them in like F-26. Keycloak's hosted registration is turned off. Duplicate username/email, profile and password-policy errors surface as problem details. Min. password length 8 (checked by the backend). No rate limiting on sign-up yet |
| F-30 | CI/CD: GitHub Actions for tests + build, Docker images to a registry, Kubernetes deploy script | 🚧 In progress | `ci.yml` on push; `images.yml` (manual, waits for / needs CI green for the commit) pushes to GHCR; `deploy.yml` (manual, waits for / needs Images green) runs `deploy/deploy.sh`. Dockerfiles and `deploy/k8s/` manifests for backend + frontend. Environment-neutral images: the frontend reads its URLs at runtime (`/config.js` from container env), Deploy picks a GitHub environment. CI green on GitHub; GitHub environments, cluster, Postgres and Keycloak hosting still to set up — see `deploy/README.md` |
| F-31 | Shared app version `major.minor.update` for frontend, backend and images | 🚧 In progress | `VERSION` holds major.minor (set by hand); each Images run assigns the next update number from the `v<major.minor>.*` git tags and tags the commit (`.github/scripts/next-version.sh`). Images tagged `<version>` and `sha-<short commit>`; backend shows it at `/actuator/info`, frontend in the account menu; Deploy takes a version. Not yet run on GitHub |

### Households

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| F-07 | Create household (creator becomes OWNER)     | ✅ Done | Any member can create invites |
| F-08 | Invite members via expiring link/token       | ✅ Done | Single-use, 7-day expiry, copy/share link |
| F-09 | Join household from invite link after login  | ✅ Done | Returns to invite after sign-in; idempotent |
| F-10 | Leave household                              | ✅ Done | Owner leaving promotes oldest member; last deletes |
| F-11 | Owner removes a member                       | ✅ Done |                              |
| F-12 | Membership-based access control on all household data | ✅ Done | Non-members get 404, non-owners 403 |

### Lists

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| F-13 | Create, rename, delete (soft delete) lists within a household | ✅ Done | Client-generated ids, idempotent PUT |
| F-27 | Show each list's creation date (household page rows and list header) | ✅ Done | "Today", "Yesterday", weekday within a week, else short date; full date on hover |

### Items

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| F-14 | Add item with name, optional quantity and note; fast entry (enter adds next) | ✅ Done | Optimistic UI; note via edit |
| F-15 | Edit and delete items                        | ✅ Done | Tap item to edit; soft delete |
| F-16 | Tick / untick as bought; bought items move to a done section | ✅ Done | Records who ticked it (doneBy) |
| F-17 | "Clear bought items" action                  | ✅ Done |                              |
| F-18 | Show who added each item                     | ✅ Done |                              |
| F-19 | Duplicate hint ("Milk is already on the list") | ✅ Done | Client-side, case-insensitive; still allowed |

### Sync & offline

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| F-20 | Local-first store in IndexedDB (Dexie)       | 🚧 In progress | schema defined, not wired to UI |
| F-21 | Outbox push with idempotent ops (opId)       | 📋 Planned |                              |
| F-22 | Pull changes via GET /api/sync?since={version}; tombstones for deletes | 📋 Planned |                              |
| F-23 | Live updates via WebSocket (`/api/live`)     | ✅ Done | Open list updates instantly; reloads after reconnect; single backend instance only |
| F-24 | Offline/syncing status indicator             | 📋 Planned |                              |
| F-25 | Installable PWA with precached app shell     | 🚧 In progress | service worker generated, no icons/offline UX yet |

## Later (post-MVP)

| ID   | Feature                                      | Status | Notes                        |
|------|----------------------------------------------|--------|------------------------------|
| L-01 | Native apps via Capacitor                    | 💡 Later |                              |
| L-02 | Categories / aisle sorting                   | 💡 Later |                              |
| L-03 | Autocomplete from item history               | 💡 Later |                              |
| L-04 | Recurring items                              | 💡 Later |                              |
| L-05 | Push notifications                           | 💡 Later |                              |
| L-06 | Prices & budget                              | 💡 Later |                              |
| L-07 | Recipes                                      | 💡 Later |                              |
| L-08 | Voice input                                  | 💡 Later |                              |

## How to update

- Change the status emoji when work starts or finishes
- Add new features with the next free ID (never reuse IDs)
- Keep the Summary counts in sync with detailed tables
