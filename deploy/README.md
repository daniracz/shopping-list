# CI/CD and deployment

Three GitHub Actions workflows in `.github/workflows/`:

| Workflow      | Runs                                  | Does                                                                          |
|---------------|---------------------------------------|-------------------------------------------------------------------------------|
| `ci.yml`      | every push to `main` and pull request | backend `./gradlew build` (tests + jar), frontend `npm ci`, lint, build       |
| `images.yml`  | by hand, after CI passed              | builds both images for the commit, pushes them to GHCR as `sha-<short commit>` |
| `deploy.yml`  | by hand, after Images passed          | runs `deploy/deploy.sh sha-<short commit>` against the `KUBECONFIG` cluster   |

The chain is CI → Images → Deploy, one commit at a time: "Run workflow" on a branch uses its head commit,
and Images/Deploy check that the previous workflow succeeded for exactly that commit before doing anything
(`.github/scripts/wait-for-run.sh`). You can start them right after a push: if the previous workflow is still
running for that commit they wait for it (up to an hour), and fail only if it failed or never ran.
Deploy also takes an optional full commit SHA, to roll back to an earlier commit whose images exist.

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
docker pull ghcr.io/<owner>/shopping-list-backend:sha-<short commit>
```

## One-time setup

### GitHub (Settings → Secrets and variables → Actions)

| Kind     | Name                  | Value                                                                       |
|----------|-----------------------|-----------------------------------------------------------------------------|
| Variable | `VITE_API_URL`        | `https://<APP_HOST>` (the ingress serves `/api` on the same host)          |
| Variable | `VITE_OIDC_AUTHORITY` | `https://<keycloak host>/realms/shopping-list` (password-reset link)        |
| Variable | `VITE_OIDC_CLIENT_ID` | `shopping-list-web`                                                         |
| Variable | `APP_HOST`            | public host name, e.g. `shopping.example.com`                               |
| Secret   | `KUBECONFIG`          | kubeconfig for the cluster; put it on the `production` environment          |

The `VITE_*` values are compiled into the frontend bundle, so changing them means re-running Images. Until all
three are set, Images fails on the frontend image with a message naming the missing ones (the backend image is
still built and pushed). Deploy likewise stops early if `APP_HOST` or `KUBECONFIG` is missing.
Create the `production` environment under Settings → Environments; add required reviewers there if deploys
should need an approval.

### Cluster

The manifests in `deploy/k8s/` cover the backend and frontend only. Postgres and Keycloak run outside them
(e.g. a managed database and a separately deployed Keycloak with `infra/keycloak/realm-export.json` imported,
using a real client secret). The cluster needs ingress-nginx; add TLS (e.g. cert-manager) yourself.

Create the namespace and the backend's configuration once:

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

Run CI (automatic on push) → Images → Deploy on the same branch. To run the script locally instead:

```bash
REGISTRY=ghcr.io/daniracz APP_HOST=shopping.example.com deploy/deploy.sh sha-abc1234
```

The backend runs as a single replica with the `Recreate` strategy, because live-update sockets are held in
memory; a deploy briefly drops connections and clients reconnect.
