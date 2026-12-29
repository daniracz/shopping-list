#!/usr/bin/env bash
# Deploys the backend and frontend images with the given tag to the current kubectl context and waits for
# the rollout. Used by .github/workflows/deploy.yml; also runs locally against any cluster.
#
#   REGISTRY=ghcr.io/daniracz APP_HOST=shopping.example.com deploy/deploy.sh sha-abc1234
#
# Expects the Secrets "backend" (configuration) and "ghcr" (image pull) in the namespace (see deploy/README.md).
set -euo pipefail

TAG=${1:?usage: deploy.sh <image tag>}
: "${REGISTRY:?set REGISTRY, e.g. ghcr.io/<owner>}"
: "${APP_HOST:?set APP_HOST, the public host name of the app}"
NAMESPACE=shopping-list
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
cat >> "$work/kustomization.yaml" <<EOF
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
echo "Deployed $TAG to https://$APP_HOST"
