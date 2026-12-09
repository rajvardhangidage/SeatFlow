#!/usr/bin/env bash
# Phase 4 "done when": stop parts of the running stack and check what a user sees.
#
#   A. payment-service down: browsing works, Pay is accepted (202), the booking waits in
#      PAYMENT_PROCESSING and is CONFIRMED with exactly one payment once payment-service is back.
#   B. catalog-service down: catalog pages fail fast with a clear 503; a slot booking-service has
#      already opened can still be viewed and held; an unknown slot gets a fast 503.
#   C. Redis down: browsing, login and holds all still work (no cache, no rate limits, nothing breaks).
#   D. Rate limit: repeated logins from one IP get a 429 with Retry-After.
#
# Needs: a running stack (docker compose up -d --wait), curl, jq.
# Usage: scripts/resilience-check.sh            (BASE_URL defaults to http://localhost:8080)
# Whatever happens, every container the script stopped is started again on exit.

set -euo pipefail
cd "$(dirname "$0")/.."   # docker compose commands need the folder with docker-compose.yml

BASE_URL=${BASE_URL:-http://localhost:8080}
EMAIL=${CHECK_EMAIL:-resilience-check@seatflow.local}
PASSWORD=${CHECK_PASSWORD:-Resilience-Check-1}
UNKNOWN_SLOT=999999999   # booking-service has never opened this slot, so it must ask catalog-service

STOPPED=()
FAILURES=0
BODY=$(mktemp)
HEADERS=$(mktemp)

# ---------------------------------------------------------------- helpers

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
pass() { printf '  \033[32mPASS\033[0m %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*"; FAILURES=$((FAILURES + 1)); }

restore() {
  if [ ${#STOPPED[@]} -gt 0 ]; then
    echo; echo "Starting again: ${STOPPED[*]}"
    docker compose start "${STOPPED[@]}" >/dev/null || true
  fi
  rm -f "$BODY" "$HEADERS"
}
trap restore EXIT

stop_service() {
  docker compose stop "$1" >/dev/null
  STOPPED+=("$1")
  echo "  (stopped $1)"
}

start_service() {
  docker compose up -d --wait --wait-timeout 180 "$1" >/dev/null
  local kept=()
  for s in "${STOPPED[@]}"; do [ "$s" != "$1" ] && kept+=("$s"); done
  STOPPED=("${kept[@]+"${kept[@]}"}")
  echo "  (started $1, healthy)"
}

# wait_for_route PATH: after a restart, wait until the gateway reaches the service again (max 30 s)
# and say how long it took. "Healthy" in Compose only means the service answers its own health check;
# the gateway can need a moment longer (it saw the old container go away). The next section must
# start from a working system, otherwise it would measure the restart instead of what it tests.
wait_for_route() {
  local t0=$SECONDS code=""
  while [ $((SECONDS - t0)) -lt 30 ]; do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL$1" || echo 000)
    [ "$code" = 200 ] && break
    sleep 1
  done
  if [ "$code" = 200 ]; then echo "  (gateway reaches $1 again after $((SECONDS - t0)) s)"
  else fail "gateway still cannot reach $1 30 s after the restart (last status $code)"; fi
}

# call METHOD PATH [JSON_BODY] -> sets STATUS and SECONDS_TAKEN; body in $BODY, headers in $HEADERS
call() {
  local method=$1 path=$2 data=${3:-}
  local args=(-s -o "$BODY" -D "$HEADERS" -w '%{http_code} %{time_total}' -X "$method" "$BASE_URL$path"
              -H 'Accept: application/json')
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' --data "$data")
  local out
  out=$(curl "${args[@]}" || echo "000 0")
  STATUS=${out%% *}
  SECONDS_TAKEN=${out##* }
}

expect_status() {   # expect_status CODE "what"
  if [ "$STATUS" = "$1" ]; then pass "$2 -> $STATUS (${SECONDS_TAKEN}s)"
  else fail "$2 -> expected $1, got $STATUS: $(head -c 300 "$BODY")"; fi
}

expect_faster_than() {   # expect_faster_than SECONDS "what"
  if awk -v t="$SECONDS_TAKEN" -v max="$1" 'BEGIN { exit !(t < max) }'; then pass "$2 answered in ${SECONDS_TAKEN}s (< ${1}s)"
  else fail "$2 took ${SECONDS_TAKEN}s (expected < ${1}s)"; fi
}

expect_detail_contains() {   # expect_detail_contains TEXT "what"
  local detail
  detail=$(jq -r '.detail // empty' "$BODY" 2>/dev/null || true)
  if [[ "$detail" == *"$1"* ]]; then pass "$2: \"$detail\""
  else fail "$2: expected a message containing \"$1\", got: $(head -c 300 "$BODY")"; fi
}

expect_header() {   # expect_header NAME "what"
  if grep -qi "^$1:" "$HEADERS"; then pass "$2 ($(grep -i "^$1:" "$HEADERS" | tr -d '\r'))"
  else fail "$2: no $1 header"; fi
}

booking_status() {   # booking_status ID -> prints the status
  call GET "/api/booking/bookings/$1"
  jq -r '.status' "$BODY"
}

wait_for_status() {   # wait_for_status ID WANTED SECONDS
  local id=$1 wanted=$2 limit=$3 waited=0 current
  while [ "$waited" -lt "$limit" ]; do
    current=$(booking_status "$id")
    [ "$current" = "$wanted" ] && return 0
    sleep 2; waited=$((waited + 2))
  done
  return 1
}

log_in() {
  TOKEN=""
  call POST /api/auth/login "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}"
  if [ "$STATUS" != 200 ]; then
    # First run on this stack: create the account (registration is rate limited, so only once).
    call POST /api/auth/register "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"displayName\":\"Resilience Check\"}"
    [ "$STATUS" = 201 ] || { echo "Could not log in or register ($STATUS): $(cat "$BODY")"; exit 1; }
  fi
  TOKEN=$(jq -r '.accessToken' "$BODY")
}

# Picks an open slot with at least two free stations; sets SLOT, STATION_1, STATION_2.
pick_slot() {
  call GET /api/catalog/slots
  [ "$STATUS" = 200 ] || { echo "Cannot list slots ($STATUS). Is the stack up with CATALOG_SEED_ENABLED=true?"; exit 1; }
  for id in $(jq -r '.[].id' "$BODY" | head -30); do
    call GET "/api/booking/slots/$id/stations"
    [ "$STATUS" = 200 ] || continue
    local free
    free=$(jq -r '[.stations[] | select(.state == "AVAILABLE") | .stationId] | .[0:2] | join(" ")' "$BODY")
    if [ "$(wc -w <<<"$free")" -ge 2 ]; then
      SLOT=$id; read -r STATION_1 STATION_2 <<<"$free"; return 0
    fi
  done
  echo "No open slot with two free stations found"; exit 1
}

# ---------------------------------------------------------------- setup

command -v jq >/dev/null || { echo "This script needs jq"; exit 1; }
call GET /actuator/health
[ "$STATUS" = 200 ] || { echo "The gateway is not up at $BASE_URL. Start the stack first."; exit 1; }

say "Setup"
log_in
pick_slot
echo "  slot $SLOT, stations $STATION_1 and $STATION_2 (booking-service has now opened this slot)"

# ---------------------------------------------------------------- A

say "A. payment-service is down"
stop_service payment-service

call GET /api/catalog/zones;                  expect_status 200 "browse zones"
call GET "/api/booking/slots/$SLOT/stations"; expect_status 200 "see which stations are free"
call POST /api/booking/holds "{\"slotId\":$SLOT,\"stationIds\":[$STATION_1]}"
expect_status 201 "hold a station"
BOOKING=$(jq -r '.id' "$BODY")
call POST "/api/booking/bookings/$BOOKING/pay" '{"method":"UPI"}'
expect_status 202 "pay (accepted, payment happens later through Kafka)"
sleep 5
current=$(booking_status "$BOOKING")
[ "$current" = PAYMENT_PROCESSING ] && pass "booking waits in PAYMENT_PROCESSING while payment-service is down" \
  || fail "booking should be PAYMENT_PROCESSING, is $current"

start_service payment-service
if wait_for_status "$BOOKING" CONFIRMED 120; then pass "booking CONFIRMED after payment-service came back"
else fail "booking not CONFIRMED within 120s (is $(booking_status "$BOOKING"))"; fi
call GET /api/payment/payments/mine
payments=$(jq --argjson b "$BOOKING" '[.[] | select(.bookingId == $b)] | length' "$BODY")
[ "$payments" = 1 ] && pass "exactly one payment for booking $BOOKING" || fail "expected 1 payment for booking $BOOKING, found $payments"

# ---------------------------------------------------------------- B

say "B. catalog-service is down"
stop_service catalog-service

call GET /api/catalog/zones
expect_status 503 "browse zones"
expect_detail_contains "temporarily unavailable" "clear message"
expect_header Retry-After "tells the browser when to retry"
expect_faster_than 1 "catalog page"

call GET "/api/booking/slots/$SLOT/stations"; expect_status 200 "a slot booking-service already opened can still be viewed"
call POST /api/booking/holds "{\"slotId\":$SLOT,\"stationIds\":[$STATION_2]}"
expect_status 201 "and held"
[ "$STATUS" = 201 ] && { call POST "/api/booking/bookings/$(jq -r '.id' "$BODY")/cancel"; }

for _ in 1 2 3 4 5 6; do
  call POST /api/booking/holds "{\"slotId\":$UNKNOWN_SLOT,\"stationIds\":[1]}"
done
expect_status 503 "hold on a slot booking-service has never seen (needs the catalog)"
expect_detail_contains "catalog" "clear message"
expect_faster_than 1 "with the circuit breaker open it"

start_service catalog-service
wait_for_route /api/catalog/zones

# ---------------------------------------------------------------- C

say "C. Redis is down"
stop_service redis

call GET /api/catalog/zones;  expect_status 200 "browse zones (straight from MySQL)"
call GET /api/catalog/slots;  expect_status 200 "list slots"
log_in;                       pass "log in (rate limits are skipped, not enforced as errors)"
call POST /api/booking/holds "{\"slotId\":$SLOT,\"stationIds\":[$STATION_2]}"
expect_status 201 "hold a station"
[ "$STATUS" = 201 ] && { call POST "/api/booking/bookings/$(jq -r '.id' "$BODY")/cancel"; }

start_service redis

# ---------------------------------------------------------------- D (last: it uses up this IP's logins for a minute)

say "D. Rate limit on login"
TOKEN=""
limited=""
for attempt in $(seq 1 12); do
  call POST /api/auth/login "{\"email\":\"$EMAIL\",\"password\":\"wrong-password\"}"
  if [ "$STATUS" = 429 ]; then limited=$attempt; break; fi
done
if [ -n "$limited" ] && [ "$limited" -le 11 ]; then
  pass "login attempt $limited in a minute got 429"
  expect_detail_contains "Too many attempts" "clear message"
  expect_header Retry-After "says how long to wait"
else
  fail "no 429 after 12 login attempts"
fi

# ---------------------------------------------------------------- result

echo
if [ "$FAILURES" -eq 0 ]; then
  printf '\033[32mAll resilience checks passed.\033[0m\n'
else
  printf '\033[31m%d check(s) failed.\033[0m\n' "$FAILURES"
  exit 1
fi
