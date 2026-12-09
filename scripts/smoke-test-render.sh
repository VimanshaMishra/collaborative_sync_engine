#!/usr/bin/env bash
# End-to-end smoke test for the public Render deployment.
#
# Usage:
#   ./scripts/smoke-test-render.sh
#   API_BASE_URL=https://my-api.onrender.com \
#   WEB_BASE_URL=https://my-web.onrender.com \
#   DEMO_EMAIL=alice@example.com DEMO_PASSWORD=password123 \
#   ./scripts/smoke-test-render.sh
#
# Requires curl and jq. The first request can take ~60 seconds if the free API
# instance is asleep. The script creates a temporary document and deletes it on
# exit; it does not modify the seeded demo documents.
set -uo pipefail

API="${API_BASE_URL:-https://vimansha-collab-api.onrender.com}"
WEB="${WEB_BASE_URL:-https://vimansha-collab-web.onrender.com}"
EMAIL="${DEMO_EMAIL:-alice@example.com}"
PASSWORD="${DEMO_PASSWORD:-password123}"
TIMEOUT="${CURL_TIMEOUT:-120}"

for bin in curl jq; do
  if ! command -v "$bin" >/dev/null 2>&1; then
    echo "Missing dependency: $bin" >&2
    exit 2
  fi
done

TMP="$(mktemp -d)"
DOC_ID=""
TOKEN=""
PASS=0
FAIL=0

pass() { PASS=$((PASS + 1)); printf 'PASS  %s\n' "$1"; }
fail() {
  FAIL=$((FAIL + 1))
  printf 'FAIL  %s\n' "$1"
  [ -n "${2:-}" ] && printf '      %s\n' "$2"
}

cleanup() {
  if [ -n "$DOC_ID" ] && [ -n "$TOKEN" ]; then
    curl -sS -o /dev/null --max-time "$TIMEOUT" \
      -X DELETE "$API/api/documents/$DOC_ID" \
      -H "Authorization: Bearer $TOKEN" || true
  fi
  rm -rf "$TMP"
}
trap cleanup EXIT

json_request() { # method path body outfile [token]
  local method="$1" path="$2" body="$3" out="$4" token="${5:-}"
  local args=(-sS -o "$out" -w '%{http_code}' --max-time "$TIMEOUT"
    -X "$method" "$API$path" -H 'Content-Type: application/json' --data "$body")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  curl "${args[@]}"
}

get_request() { # path outfile [token]
  local path="$1" out="$2" token="${3:-}"
  local args=(-sS -o "$out" -w '%{http_code}' --max-time "$TIMEOUT" "$API$path")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  curl "${args[@]}"
}

printf 'API: %s\nWEB: %s\n\n' "$API" "$WEB"

# 1. API health ------------------------------------------------------------
status=$(get_request /actuator/health/readiness "$TMP/health.json")
if [ "$status" = "200" ] && jq -e '.status == "UP"' "$TMP/health.json" >/dev/null 2>&1; then
  pass "API readiness returns UP"
else
  fail "API readiness" "HTTP $status: $(head -c 200 "$TMP/health.json" 2>/dev/null)"
fi

# 2. Frontend --------------------------------------------------------------
status=$(curl -sS -o "$TMP/web.html" -w '%{http_code}' --max-time 30 "$WEB/")
if [ "$status" = "200" ] && grep -q '<title>Collab Sync</title>' "$TMP/web.html"; then
  pass "frontend loads"
else
  fail "frontend loads" "HTTP $status"
fi

# 3. Login -----------------------------------------------------------------
LOGIN_BODY=$(jq -cn --arg id "$EMAIL" --arg pw "$PASSWORD" '{identifier:$id,password:$pw}')
status=$(json_request POST /api/auth/login "$LOGIN_BODY" "$TMP/login.json")
TOKEN=$(jq -r '.accessToken // empty' "$TMP/login.json" 2>/dev/null)
if [ "$status" = "200" ] && [ -n "$TOKEN" ] &&
  jq -e --arg email "$EMAIL" '.user.email == $email' "$TMP/login.json" >/dev/null 2>&1; then
  pass "demo login works ($EMAIL)"
else
  fail "demo login" "HTTP $status: $(head -c 300 "$TMP/login.json" 2>/dev/null)"
  printf '\nCannot continue without an access token.\n'
  exit 1
fi

# 4. Document list ---------------------------------------------------------
status=$(get_request /api/documents "$TMP/docs.json" "$TOKEN")
if [ "$status" = "200" ] && jq -e 'type == "array"' "$TMP/docs.json" >/dev/null 2>&1; then
  pass "document list returns an array ($(jq 'length' "$TMP/docs.json") documents)"
else
  fail "document list" "HTTP $status"
fi

# 5. Create / update document ---------------------------------------------
CREATE_BODY=$(jq -cn --arg t "Smoke Test $(date +%s)" '{title:$t}')
status=$(json_request POST /api/documents "$CREATE_BODY" "$TMP/create.json" "$TOKEN")
DOC_ID=$(jq -r '.id // empty' "$TMP/create.json" 2>/dev/null)
if [ "$status" = "201" ] && [ -n "$DOC_ID" ] &&
  jq -e '.version == 1 and .role == "OWNER"' "$TMP/create.json" >/dev/null 2>&1; then
  pass "create document"
else
  fail "create document" "HTTP $status: $(head -c 300 "$TMP/create.json" 2>/dev/null)"
  exit 1
fi

UPDATE_BODY=$(jq -cn '{title:"Smoke Test Updated",content:[{insert:"hello from smoke test\n"}]}')
status=$(json_request PUT "/api/documents/$DOC_ID" "$UPDATE_BODY" "$TMP/update.json" "$TOKEN")
if [ "$status" = "200" ] &&
  jq -e '.title == "Smoke Test Updated" and .version == 2 and
    any(.content[]?; (.insert // "") | contains("hello from smoke test"))' \
    "$TMP/update.json" >/dev/null 2>&1; then
  pass "update document content (version 2)"
else
  fail "update document content" "HTTP $status: $(head -c 300 "$TMP/update.json" 2>/dev/null)"
fi

# 6. Version history -------------------------------------------------------
LABEL="smoke-$(date +%s)"
VERSION_BODY=$(jq -cn --arg label "$LABEL" '{label:$label}')
status=$(json_request POST "/api/documents/$DOC_ID/versions" "$VERSION_BODY" "$TMP/version.json" "$TOKEN")
VER_ID=$(jq -r '.id // empty' "$TMP/version.json" 2>/dev/null)
if [ "$status" = "201" ] && [ -n "$VER_ID" ] &&
  jq -e --arg label "$LABEL" '.label == $label' "$TMP/version.json" >/dev/null 2>&1; then
  pass "create version checkpoint"
else
  fail "create version checkpoint" "HTTP $status: $(head -c 300 "$TMP/version.json" 2>/dev/null)"
fi

status=$(get_request "/api/documents/$DOC_ID/versions" "$TMP/versions.json" "$TOKEN")
if [ "$status" = "200" ] &&
  jq -e --arg label "$LABEL" 'any(.[]; .label == $label)' "$TMP/versions.json" >/dev/null 2>&1; then
  pass "list version history"
else
  fail "list version history" "HTTP $status"
fi

SECOND_BODY=$(jq -cn '{title:"Smoke Test Updated",content:[{insert:"second edit\n"}]}')
curl -sS -o "$TMP/second.json" --max-time "$TIMEOUT" -X PUT \
  "$API/api/documents/$DOC_ID" -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' --data "$SECOND_BODY" >/dev/null 2>&1 || true

if [ -n "$VER_ID" ]; then
  status=$(curl -sS -o "$TMP/restore.json" -w '%{http_code}' --max-time "$TIMEOUT" \
    -X POST "$API/api/documents/$DOC_ID/versions/$VER_ID/restore" \
    -H "Authorization: Bearer $TOKEN")
  if [ "$status" = "200" ] &&
    jq -e 'any(.content[]?; (.insert // "") | contains("hello from smoke test"))' \
      "$TMP/restore.json" >/dev/null 2>&1; then
    pass "restore a previous version"
  else
    fail "restore a previous version" "HTTP $status"
  fi
fi

# 7. Sharing ---------------------------------------------------------------
SHARE_BODY=$(jq -cn '{email:"bob@example.com",role:"VIEWER"}')
status=$(json_request POST "/api/documents/$DOC_ID/share" "$SHARE_BODY" "$TMP/share.json" "$TOKEN")
share_type=$(jq -r '.type // empty' "$TMP/share.json" 2>/dev/null)
if [ "$status" = "200" ] && { [ "$share_type" = "collaborator" ] || [ "$share_type" = "invite" ]; }; then
  pass "share document ($share_type)"
else
  fail "share document" "HTTP $status: $(head -c 300 "$TMP/share.json" 2>/dev/null)"
fi

status=$(get_request "/api/documents/$DOC_ID/collaborators" "$TMP/collab.json" "$TOKEN")
if [ "$status" = "200" ] &&
  jq -e --arg email "$EMAIL" 'any(.[]; .email == $email and .role == "OWNER")' \
    "$TMP/collab.json" >/dev/null 2>&1; then
  pass "list collaborators"
else
  fail "list collaborators" "HTTP $status"
fi

status=$(get_request "/api/documents/$DOC_ID/recovery" "$TMP/recovery.json" "$TOKEN")
if [ "$status" = "200" ] &&
  jq -e '.matchesCurrent == true' "$TMP/recovery.json" >/dev/null 2>&1; then
  pass "operation-log recovery matches current state"
else
  fail "operation-log recovery" "HTTP $status: $(head -c 300 "$TMP/recovery.json" 2>/dev/null)"
fi

# 8. CORS ------------------------------------------------------------------
curl -sS -D "$TMP/cors.headers" -o /dev/null --max-time 30 \
  -X OPTIONS "$API/api/documents" \
  -H "Origin: $WEB" \
  -H 'Access-Control-Request-Method: GET' \
  -H 'Access-Control-Request-Headers: authorization' >/dev/null 2>&1 || true
if grep -qi "^access-control-allow-origin: $WEB" "$TMP/cors.headers" &&
  grep -qi '^access-control-allow-headers: .*authorization' "$TMP/cors.headers"; then
  pass "CORS allows the frontend origin"
else
  fail "CORS allows the frontend origin"
fi

status=$(curl -sS -o /dev/null -w '%{http_code}' --max-time 30 \
  -X OPTIONS "$API/api/documents" \
  -H 'Origin: https://evil.example.com' \
  -H 'Access-Control-Request-Method: GET' 2>/dev/null || true)
if [ "$status" = "403" ]; then
  pass "CORS rejects an unknown origin"
else
  fail "CORS rejects an unknown origin" "HTTP $status"
fi

# 9. WebSocket handshake ---------------------------------------------------
QTOKEN=$(jq -rn --arg t "$TOKEN" '$t | @uri')
curl -sS -D "$TMP/ws.headers" -o /dev/null --http1.1 --max-time 3 \
  "$API/ws?token=$QTOKEN" \
  -H "Origin: $WEB" \
  -H 'Connection: Upgrade' \
  -H 'Upgrade: websocket' \
  -H 'Sec-WebSocket-Version: 13' \
  -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' >/dev/null 2>&1 || true
if head -1 "$TMP/ws.headers" 2>/dev/null | grep -q '101'; then
  pass "WebSocket handshake (authenticated + allowed origin)"
else
  fail "WebSocket handshake" "$(head -1 "$TMP/ws.headers" 2>/dev/null)"
fi

status=$(curl -sS -o /dev/null -w '%{http_code}' --http1.1 --max-time 5 \
  "$API/ws?token=$QTOKEN" \
  -H 'Origin: https://evil.example.com' \
  -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
  -H 'Sec-WebSocket-Version: 13' \
  -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' 2>/dev/null || true)
if [ "$status" = "403" ]; then
  pass "WebSocket rejects an unknown origin"
else
  fail "WebSocket rejects an unknown origin" "HTTP $status"
fi

status=$(curl -sS -o /dev/null -w '%{http_code}' --http1.1 --max-time 5 \
  "$API/ws" \
  -H "Origin: $WEB" \
  -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
  -H 'Sec-WebSocket-Version: 13' \
  -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' 2>/dev/null || true)
if [ "$status" = "401" ]; then
  pass "WebSocket requires a token"
else
  fail "WebSocket requires a token" "HTTP $status"
fi

# 10. Static site ----------------------------------------------------------
status=$(curl -sS -o /dev/null -w '%{http_code}' --max-time 30 \
  "$WEB/documents/smoke-test" 2>/dev/null || true)
if [ "$status" = "200" ]; then
  pass "SPA deep-link fallback"
else
  fail "SPA deep-link fallback" "HTTP $status"
fi

curl -sS -D "$TMP/web.headers" -o /dev/null --max-time 30 "$WEB/" >/dev/null 2>&1 || true
if grep -qi '^x-frame-options: DENY' "$TMP/web.headers" &&
  grep -qi '^x-content-type-options: nosniff' "$TMP/web.headers" &&
  grep -qi '^referrer-policy: strict-origin-when-cross-origin' "$TMP/web.headers"; then
  pass "static security headers"
else
  fail "static security headers"
fi

API_HOST=$(printf '%s' "$API" | sed -E 's#^https?://##; s#/.*$##')
ASSET=$(grep -o '/assets/index-[^"]*\.js' "$TMP/web.html" | head -1)
if [ -n "$ASSET" ] &&
  curl -fsS --max-time 30 "$WEB$ASSET" -o "$TMP/app.js" 2>/dev/null &&
  grep -q "https://$API_HOST/api" "$TMP/app.js" &&
  grep -q "wss://$API_HOST/ws" "$TMP/app.js"; then
  pass "bundle points at $API_HOST"
else
  fail "bundle API/WS URLs"
fi

printf '\n%d passed, %d failed\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ]
