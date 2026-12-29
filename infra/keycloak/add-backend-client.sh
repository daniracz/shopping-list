#!/usr/bin/env bash
# Brings an existing local "shopping-list" realm up to date for the in-app login (F-26) and registration (F-29)
# without wiping data: creates the confidential "shopping-list-backend" client (copied from realm-export.json),
# gives it a service account that may create users, turns off Keycloak's hosted registration page and turns on
# brute-force protection. Safe to run repeatedly. A fresh `docker compose up` imports all of this already.
set -euo pipefail

KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
REALM="shopping-list"
CLIENT_ID="shopping-list-backend"
HERE="$(cd "$(dirname "$0")" && pwd)"

token=$(curl -sf "$KEYCLOAK_URL/realms/master/protocol/openid-connect/token" \
  -d grant_type=password -d client_id=admin-cli \
  -d "username=${KEYCLOAK_ADMIN:-admin}" -d "password=${KEYCLOAK_ADMIN_PASSWORD:-admin}" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["access_token"])')
auth=(-H "Authorization: Bearer $token" -H "Content-Type: application/json")
admin="$KEYCLOAK_URL/admin/realms/$REALM"

# Prints the internal id of a client, or nothing when it doesn't exist.
client_uuid() {
  curl -sf "${auth[@]}" "$admin/clients?clientId=$1" | python3 -c 'import json,sys; c=json.load(sys.stdin); print(c[0]["id"] if c else "")'
}

uuid=$(client_uuid "$CLIENT_ID")
if [ -z "$uuid" ]; then
  python3 -c '
import json, sys
realm = json.load(open(sys.argv[1]))
print(json.dumps(next(c for c in realm["clients"] if c["clientId"] == sys.argv[2])))
' "$HERE/realm-export.json" "$CLIENT_ID" |
    curl -sf "${auth[@]}" -X POST "$admin/clients" --data-binary @-
  echo "Created client $CLIENT_ID"
  uuid=$(client_uuid "$CLIENT_ID")
else
  echo "Client $CLIENT_ID already exists"
fi

# Registration (F-29): the backend creates users as this client's service account.
curl -sf "${auth[@]}" "$admin/clients/$uuid" |
  python3 -c 'import json,sys; c=json.load(sys.stdin); c["serviceAccountsEnabled"]=True; print(json.dumps(c))' |
  curl -sf "${auth[@]}" -X PUT "$admin/clients/$uuid" --data-binary @-
service_user=$(curl -sf "${auth[@]}" "$admin/clients/$uuid/service-account-user" |
  python3 -c 'import json,sys; print(json.load(sys.stdin)["id"])')
realm_management=$(client_uuid realm-management)
curl -sf "${auth[@]}" "$admin/clients/$realm_management/roles/manage-users" |
  python3 -c 'import json,sys; print(json.dumps([json.load(sys.stdin)]))' |
  curl -sf "${auth[@]}" -X POST "$admin/users/$service_user/role-mappings/clients/$realm_management" --data-binary @-
echo "Service account of $CLIENT_ID can manage users"

curl -sf "${auth[@]}" -X PUT "$admin" --data '{"bruteForceProtected": true, "registrationAllowed": false}'
echo "Brute-force protection on, Keycloak's own registration page off"
