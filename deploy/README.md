# CI/CD and deployment

Four GitHub Actions workflows in `.github/workflows/`:

| Workflow            | Runs                                            | Does                                                                    |
|---------------------|-------------------------------------------------|-------------------------------------------------------------------------|
| `ci.yml`            | every push to `main` and pull request           | backend `./gradlew build` (unit tests + coverage gate + jar), frontend `npm ci`, lint, build |
| `service-tests.yml` | automatically, after CI passed for a push to `main` | backend `./gradlew serviceTest` (PostgreSQL in Testcontainers + coverage gate) |
| `images.yml`        | by hand, after CI and Service tests passed      | gives the commit a version, pushes both images to GHCR as `<version>` and `sha-<short commit>` |
| `deploy.yml`        | by hand, after Images passed                    | runs `deploy/deploy.sh <version>` against the `KUBECONFIG` cluster      |

The chain is CI → Service tests → Images → Deploy, one commit at a time. Service tests start by themselves
(`workflow_run`) when CI succeeds for a push to `main`; they never run for pull requests or other branches, so
only commits on `main` can get images. "Run workflow" on a branch uses its head commit, and Images/Deploy check
that the previous workflows succeeded for exactly that commit before doing anything
(`.github/scripts/wait-for-run.sh`; Images requires both CI and Service tests). You can start them right after a
push: if a previous workflow is still running (or Service tests have not started yet) for that commit they wait
for it (up to an hour each), and fail only if it failed or never ran. Service tests runs are titled
`Service tests for <commit>`, the commit CI tested.
Deploy also takes an optional version (e.g. `1.0.12`) or full commit SHA, to roll back to an earlier version.

## Versions

Frontend and backend share one version, `major.minor.update`, e.g. `1.0.12`:

- **major.minor** is in the `VERSION` file at the repository root. Change it by hand (commit `1.1`) when you
  want a new base; the next Images run then produces `1.1.0`.
- **update** is counted by Images (`.github/scripts/next-version.sh`): one more than the highest `v<major.minor>.*`
  git tag, starting at 0. Images tags the commit `v<version>` and pushes the tag, so every version maps to one
  commit (see the repository's **Tags**). Re-running Images for a commit that already has a version reuses it;
  a failed run that got as far as tagging keeps its number, so there can be gaps.
- Images builds with that version: images are tagged `<version>` and `sha-<short commit>` and labelled
  `org.opencontainers.image.version`; the backend reports it at `/actuator/info` (`build.version`), and the
  frontend shows it at the bottom of the account menu.
- Local and CI builds outside Images are `<major.minor>.0-dev`.

Images go to `ghcr.io/<owner>/shopping-list-backend` and `…/shopping-list-frontend`, pushed with the workflow's
own `GITHUB_TOKEN` (no registry secrets needed). They are private packages, like the repository.

### GHCR

Nothing to create up front: the first Images run creates both packages under your account. Because the images
carry the label `org.opencontainers.image.source=<repo URL>`, GitHub links each package to this repository, so
they show on the repository's front page under **Packages** and the repository's workflows keep write access.
To look at them: your profile → **Packages**, or `https://github.com/users/<owner>/packages`.

If a package was ever created by hand or from another repository, its Images push fails with `denied`; then open
the package → **Package settings** → **Manage Actions access**, add this repository, and give it the **Write** role.

Locally (for example to pull an image or deploy by hand), log in with a personal access token (classic) that has
`read:packages` (add `write:packages` to push):

```bash
echo <token> | docker login ghcr.io -u <github user> --password-stdin
docker pull ghcr.io/<owner>/shopping-list-backend:<version>
```

## One-time setup

### GitHub environments (Settings → Environments)

The images hold no environment settings, so one Images run can be deployed to any number of environments
(e.g. `staging`, `production`). Create one GitHub environment per target; Deploy asks which one to use and
reads that environment's variables and secrets. Add required reviewers to an environment if its deploys should
need an approval.

| Kind     | Name             | Value                                                                              |
|----------|------------------|------------------------------------------------------------------------------------|
| Variable | `APP_HOST`       | public host name, e.g. `shopping.example.com` (required)                           |
| Variable | `OIDC_AUTHORITY` | `https://<keycloak host>/realms/shopping-list`, as the browser reaches it (required) |
| Variable | `API_URL`        | backend origin for the frontend; leave unset to use `https://<APP_HOST>/api`, which the ingress serves |
| Variable | `OIDC_CLIENT_ID` | public Keycloak client for the password-reset link; default `shopping-list-web`    |
| Variable | `NAMESPACE`      | Kubernetes namespace; default `shopping-list` (give each environment its own if they share a cluster) |
| Secret   | `KUBECONFIG`     | kubeconfig for that environment's cluster (required)                               |

A variable set on the repository (Settings → Secrets and variables → Actions) applies to every environment
that doesn't set its own, e.g. `OIDC_CLIENT_ID`. Deploy stops early, naming what is missing, if a required
value isn't set. Images needs no variables.

How the frontend gets its settings: `deploy.sh` puts `API_URL`, `OIDC_AUTHORITY` and `OIDC_CLIENT_ID` in the
ConfigMap `frontend-config`, the frontend container gets them as environment variables, and its nginx serves
them as `/config.js` (`frontend/nginx.conf.template`), which the app reads at startup (`frontend/src/config.ts`).
Changing a value only needs a new Deploy, not a new image. If `API_URL` points to another host, add the
app's origin to the backend's `APP_CORS_ALLOWED_ORIGINS`.

### Cluster

The manifests in `deploy/k8s/` cover the backend and frontend only. Postgres and Keycloak run outside them
(e.g. a managed database and a separately deployed Keycloak with `infra/keycloak/realm-export.json` imported,
using a real client secret). The cluster needs ingress-nginx; add TLS (e.g. cert-manager) yourself.

Create the namespace and the backend's configuration once per environment (use that environment's
`NAMESPACE` in place of `shopping-list`):

```bash
kubectl create namespace shopping-list
kubectl -n shopping-list create secret generic backend \
  --from-literal=SPRING_DATASOURCE_URL=jdbc:postgresql://<db host>:5432/shopping \
  --from-literal=SPRING_DATASOURCE_USERNAME=shopping \
  --from-literal=SPRING_DATASOURCE_PASSWORD=<password> \
  --from-literal=KEYCLOAK_ISSUER_URI=https://<keycloak host>/realms/shopping-list \
  --from-literal=KEYCLOAK_CLIENT_SECRET=<shopping-list-backend client secret> \
  --from-literal=APP_CORS_ALLOWED_ORIGINS=https://<APP_HOST>
```

The cluster pulls the private GHCR images with the pull secret `ghcr`. Create a GitHub personal access token
(classic) with only the `read:packages` scope, then:

```bash
kubectl -n shopping-list create secret docker-registry ghcr \
  --docker-server=ghcr.io --docker-username=<github user> --docker-password=<token>
```

## Deploying

Push to `main` (CI, then Service tests, run automatically) → Images → Deploy on `main`, choosing the environment in Deploy. To promote
a version, run Deploy again with another environment and that version. To run the script locally instead:

```bash
REGISTRY=ghcr.io/daniracz APP_HOST=shopping.example.com \
  OIDC_AUTHORITY=https://id.example.com/realms/shopping-list deploy/deploy.sh 1.0.12
```

The backend runs as a single replica with the `Recreate` strategy, because live-update sockets are held in
memory; a deploy briefly drops connections and clients reconnect.
