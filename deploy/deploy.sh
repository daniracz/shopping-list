#!/usr/bin/env bash
# Deploys the backend and frontend images with the given tag (an application version such as 1.0.12, or
# sha-<short commit>) to the current kubectl context and waits for the rollout. Used by
# .github/workflows/deploy.yml; also runs locally against any cluster.
#
#   REGISTRY=ghcr.io/daniracz APP_HOST=shopping.example.com \
#     OIDC_AUTHORITY=https://id.example.com/realms/shopping-list deploy/deploy.sh 1.0.12
#
# The images are the same for every environment; what differs comes from these variables:
#   APP_HOST        public host name (ingress)                                   required
#   OIDC_AUTHORITY  Keycloak realm URL the browser can reach (frontend links)   required
#   API_URL         backend origin for the frontend; empty = APP_HOST's /api     optional
#   OIDC_CLIENT_ID  public Keycloak client (password-reset link)                 default shopping-list-web
#   NAMESPACE       Kubernetes namespace, one per environment                    default shopping-list
#
# Expects the Secrets "backend" (configuration) and "ghcr" (image pull) in the namespace (see deploy/README.md).
set -euo pipefail

TAG=${1:?usage: deploy.sh <image tag, e.g. 1.0.12>}
: "${REGISTRY:?set REGISTRY, e.g. ghcr.io/<owner>}"
: "${APP_HOST:?set APP_HOST, the public host name of the app}"
: "${OIDC_AUTHORITY:?set OIDC_AUTHORITY, e.g. https://<keycloak host>/realms/shopping-list}"
API_URL=${API_URL:-}
OIDC_CLIENT_ID=${OIDC_CLIENT_ID:-shopping-list-web}
NAMESPACE=${NAMESPACE:-shopping-list}
K8S_DIR="$(cd "$(dirname "$0")" && pwd)/k8s"

for secret in backend ghcr; do
  if ! kubectl -n "$NAMESPACE" get secret "$secret" >/dev/null 2>&1; then
    echo "Secret '$secret' is missing in namespace $NAMESPACE (see deploy/README.md)" >&2
    exit 1
  fi
done

# Render into a scratch copy so the checked-in manifests keep their placeholders.
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$K8S_DIR"/*.yaml "$work"/
sed "s/APP_HOST/$APP_HOST/g" "$K8S_DIR/ingress.yaml" > "$work/ingress.yaml"
sed "s/^namespace: .*/namespace: $NAMESPACE/" "$K8S_DIR/kustomization.yaml" > "$work/kustomization.yaml"
# The frontend container serves these as /config.js (frontend/nginx.conf.template). The generated ConfigMap's
# name carries a content hash, so changing a value rolls the frontend.
cat >> "$work/kustomization.yaml" <<EOF
configMapGenerator:
  - name: frontend-config
    literals:
      - API_URL=$API_URL
      - OIDC_AUTHORITY=$OIDC_AUTHORITY
      - OIDC_CLIENT_ID=$OIDC_CLIENT_ID
images:
  - name: shopping-list-backend
    newName: $REGISTRY/shopping-list-backend
    newTag: $TAG
  - name: shopping-list-frontend
    newName: $REGISTRY/shopping-list-frontend
    newTag: $TAG
EOF

kubectl apply -k "$work"
kubectl -n "$NAMESPACE" rollout status deployment/backend --timeout=5m
kubectl -n "$NAMESPACE" rollout status deployment/frontend --timeout=2m
echo "Deployed $TAG to https://$APP_HOST (namespace $NAMESPACE)"
