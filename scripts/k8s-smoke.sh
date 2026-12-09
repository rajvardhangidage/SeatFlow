#!/usr/bin/env bash
# Phase 6: checks a SeatFlow deployment on Kubernetes (kind) from the outside, like a user would.
#
#   1. Every pod is Ready and the kafka-topics Job finished.
#   2. Only the Ingress is reachable from outside: every Service is ClusterIP, and the Ingress
#      serves the frontend and /api but not /actuator.
#   3. One booking, end to end through the Ingress: register, hold, pay, CONFIRMED (via Kafka),
#      and the confirmation email arrives in Mailpit.
#   4. No pod restarted while the test ran. The count during startup is printed: it should be 0,
#      because the services wait for MySQL (init container). A Job that retries while Kafka starts
#      is not counted: only Deployments and StatefulSets.
#
# Needs: kubectl pointing at the cluster, curl, jq.
# Usage: scripts/k8s-smoke.sh            (HOST=seatflow.localtest.me NAMESPACE=seatflow by default)

set -euo pipefail

NS=${NAMESPACE:-seatflow}
HOST=${HOST:-seatflow.localtest.me}
EMAIL="k8s-smoke-$(date +%s)@seatflow.local"
PASSWORD=K8s-Smoke-Pass-1

FAILURES=0
BODY=$(mktemp)
PF_PID=""
cleanup() { rm -f "$BODY"; [ -n "$PF_PID" ] && kill "$PF_PID" 2>/dev/null || true; }
trap cleanup EXIT

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
pass() { printf '  \033[32mPASS\033[0m %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*"; FAILURES=$((FAILURES + 1)); }

# --resolve: always send the request to this machine, even if DNS for localtest.me is unavailable.
call() {
  local method=$1 path=$2 data=${3:-} extra=${4:-}
  local args=(-s -o "$BODY" -w '%{http_code}' -X "$method" --resolve "$HOST:80:127.0.0.1"
              "http://$HOST$path" -H 'Accept: application/json')
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' --data "$data")
  [ -n "$extra" ] && args+=(-H "$extra")
  STATUS=$(curl "${args[@]}" || echo 000)
}

# Restarts of the long-running pods (not the kafka-topics Job, which may retry while Kafka starts).
restarts() {
  kubectl -n "$NS" get pods -o json \
    | jq '[.items[] | select(.metadata.ownerReferences[0].kind != "Job") | .status.containerStatuses[]?.restartCount] | add // 0'
}

command -v jq >/dev/null || { echo "This script needs jq"; exit 1; }

# ---------------------------------------------------------------- 1. ready

say "1. Every pod is Ready"
kubectl -n "$NS" wait --for=condition=complete job/kafka-topics --timeout=300s >/dev/null \
  && pass "kafka-topics Job completed" || fail "kafka-topics Job did not complete"
if kubectl -n "$NS" wait --for=condition=Available deploy --all --timeout=600s >/dev/null \
   && kubectl -n "$NS" rollout status statefulset --timeout=300s >/dev/null; then
  pass "all Deployments and StatefulSets are available"
else
  fail "not everything became ready:"; kubectl -n "$NS" get pods
fi
RESTARTS_BEFORE=$(restarts)

# ---------------------------------------------------------------- 2. only the Ingress is public

say "2. Only the frontend and the API are reachable from outside"
open=$(kubectl -n "$NS" get svc -o json | jq -r '[.items[] | select(.spec.type != "ClusterIP") | .metadata.name] | join(" ")')
[ -z "$open" ] && pass "every Service is ClusterIP (internal)" || fail "Services exposed outside the cluster: $open"

call GET /
[ "$STATUS" = 200 ] && grep -q SeatFlow "$BODY" && pass "GET / serves the frontend" || fail "GET / returned $STATUS"
for _ in $(seq 1 30); do call GET /api/catalog/slots; [ "$STATUS" = 200 ] && break; sleep 2; done
[ "$STATUS" = 200 ] && pass "GET /api/catalog/slots reaches the gateway ($(jq length "$BODY") slots)" \
  || fail "GET /api/catalog/slots returned $STATUS"
# Metrics must not leak. (/actuator/... falls under the Ingress's "/" rule, so the frontend answers
# it with its index.html and status 200: what matters is that no metrics text comes back.)
for path in /actuator/prometheus /api/actuator/prometheus; do
  call GET "$path"
  if grep -q '^# HELP' "$BODY"; then fail "$path serves metrics to the outside world"
  else pass "$path does not expose metrics ($STATUS)"; fi
done

# ---------------------------------------------------------------- 3. one booking

say "3. Book and pay through the Ingress"
TOKEN=""
call POST /api/auth/register "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"displayName\":\"K8s Smoke\"}"
[ "$STATUS" = 201 ] || { fail "register returned $STATUS: $(cat "$BODY")"; exit 1; }
TOKEN=$(jq -r '.accessToken' "$BODY")
pass "registered and got a token"

SLOT=""; STATION=""
call GET /api/catalog/slots
for id in $(jq -r '.[].id' "$BODY" | head -30); do
  call GET "/api/booking/slots/$id/stations"
  [ "$STATUS" = 200 ] || continue
  STATION=$(jq -r '[.stations[] | select(.state == "AVAILABLE") | .stationId][0] // empty' "$BODY")
  if [ -n "$STATION" ]; then SLOT=$id; break; fi
done
[ -n "$SLOT" ] || { fail "no open slot with a free station"; exit 1; }

call POST /api/booking/holds "{\"slotId\":$SLOT,\"stationIds\":[$STATION]}"
[ "$STATUS" = 201 ] || { fail "hold returned $STATUS: $(cat "$BODY")"; exit 1; }
BOOKING=$(jq -r '.id' "$BODY")
pass "held station $STATION in slot $SLOT (booking $BOOKING)"

call POST "/api/booking/bookings/$BOOKING/pay" '{"method":"UPI"}' "Idempotency-Key: k8s-smoke-$BOOKING"
[ "$STATUS" = 202 ] && pass "payment accepted" || { fail "pay returned $STATUS: $(cat "$BODY")"; exit 1; }

status=""
for _ in $(seq 1 45); do
  call GET "/api/booking/bookings/$BOOKING"
  status=$(jq -r '.status' "$BODY")
  [ "$status" = CONFIRMED ] && break
  sleep 2
done
[ "$status" = CONFIRMED ] && pass "booking is CONFIRMED (payment went through Kafka and back)" \
  || fail "booking is $status, not CONFIRMED"

# Mailpit is internal: reach it through a temporary port-forward.
kubectl -n "$NS" port-forward svc/mailpit 18025:8025 >/dev/null 2>&1 &
PF_PID=$!
found=""
for _ in $(seq 1 30); do
  if curl -fsS -G http://127.0.0.1:18025/api/v1/search --data-urlencode "query=to:$EMAIL" -o "$BODY" 2>/dev/null \
     && [ "$(jq '.messages_count' "$BODY")" -ge 1 ]; then found=yes; break; fi
  sleep 2
done
[ -n "$found" ] && pass "confirmation email arrived: \"$(jq -r '.messages[0].Subject' "$BODY")\"" \
  || fail "no email to $EMAIL in Mailpit"

# ---------------------------------------------------------------- 4. stable

say "4. Nothing restarted during the test"
RESTARTS_AFTER=$(restarts)
[ "$RESTARTS_AFTER" = "$RESTARTS_BEFORE" ] \
  && pass "no restarts while in use ($RESTARTS_BEFORE during startup)" \
  || { fail "pods restarted during the test ($RESTARTS_BEFORE -> $RESTARTS_AFTER)"; kubectl -n "$NS" get pods; }

echo
if [ "$FAILURES" -eq 0 ]; then
  printf '\033[32mAll Kubernetes checks passed.\033[0m\n'
else
  printf '\033[31m%d check(s) failed.\033[0m\n' "$FAILURES"
  exit 1
fi
