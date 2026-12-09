#!/usr/bin/env bash
# Phase 5 "done when": one booking can be followed across every service in Zipkin.
#
#   1. Book and pay through the gateway, like the browser does. The gateway answers with X-Trace-Id.
#   2. Wait until the booking is CONFIRMED (payment went through Kafka and came back).
#   3. Ask Zipkin for that one trace and check that it contains:
#        api-gateway -> booking-service -> outbox publish -> Kafka -> payment-service
#        -> Kafka -> booking-service -> Kafka -> notification-service
#   4. Check the other phase 5 pieces: the same trace id is in the services' JSON log lines,
#      Prometheus scrapes all six services, and the Grafana dashboard exists.
#
# Needs: a running stack (docker compose up -d --wait), curl, jq.
# Usage: scripts/trace-check.sh

set -euo pipefail
cd "$(dirname "$0")/.."   # docker compose commands need the folder with docker-compose.yml

BASE_URL=${BASE_URL:-http://localhost:8080}
ZIPKIN_URL=${ZIPKIN_URL:-http://localhost:9411}
PROMETHEUS_URL=${PROMETHEUS_URL:-http://localhost:9090}
GRAFANA_URL=${GRAFANA_URL:-http://localhost:3001}
EMAIL=${CHECK_EMAIL:-trace-check@seatflow.local}
PASSWORD=${CHECK_PASSWORD:-Trace-Check-Pass-1}

FAILURES=0
BODY=$(mktemp)
HEADERS=$(mktemp)
trap 'rm -f "$BODY" "$HEADERS"' EXIT

say()  { printf '\n\033[1m%s\033[0m\n' "$*"; }
pass() { printf '  \033[32mPASS\033[0m %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*"; FAILURES=$((FAILURES + 1)); }

# call METHOD PATH [JSON_BODY] [EXTRA_HEADER] -> sets STATUS; body in $BODY, headers in $HEADERS
call() {
  local method=$1 path=$2 data=${3:-} extra=${4:-}
  local args=(-s -o "$BODY" -D "$HEADERS" -w '%{http_code}' -X "$method" "$BASE_URL$path" -H 'Accept: application/json')
  [ -n "${TOKEN:-}" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' --data "$data")
  [ -n "$extra" ] && args+=(-H "$extra")
  STATUS=$(curl "${args[@]}" || echo 000)
}

header() { grep -i "^$1:" "$HEADERS" | head -1 | cut -d' ' -f2- | tr -d '\r'; }

# ---------------------------------------------------------------- 1. book and pay

command -v jq >/dev/null || { echo "This script needs jq"; exit 1; }
call GET /actuator/health
[ "$STATUS" = 200 ] || { echo "The gateway is not up at $BASE_URL. Start the stack first."; exit 1; }

say "1. Book and pay through the gateway"
TOKEN=""
call POST /api/auth/login "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}"
if [ "$STATUS" != 200 ]; then
  call POST /api/auth/register "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"displayName\":\"Trace Check\"}"
  [ "$STATUS" = 201 ] || { echo "Could not log in or register ($STATUS): $(cat "$BODY")"; exit 1; }
fi
TOKEN=$(jq -r '.accessToken' "$BODY")

SLOT=""; STATION=""
call GET /api/catalog/slots
for id in $(jq -r '.[].id' "$BODY" | head -30); do
  call GET "/api/booking/slots/$id/stations"
  [ "$STATUS" = 200 ] || continue
  STATION=$(jq -r '[.stations[] | select(.state == "AVAILABLE") | .stationId][0] // empty' "$BODY")
  if [ -n "$STATION" ]; then SLOT=$id; break; fi
done
[ -n "$SLOT" ] || { echo "No open slot with a free station found"; exit 1; }

call POST /api/booking/holds "{\"slotId\":$SLOT,\"stationIds\":[$STATION]}"
[ "$STATUS" = 201 ] || { echo "Hold failed ($STATUS): $(cat "$BODY")"; exit 1; }
BOOKING=$(jq -r '.id' "$BODY")

call POST "/api/booking/bookings/$BOOKING/pay" '{"method":"UPI"}' "Idempotency-Key: trace-check-$BOOKING"
[ "$STATUS" = 202 ] || { echo "Pay failed ($STATUS): $(cat "$BODY")"; exit 1; }
TRACE_ID=$(header X-Trace-Id)
if [[ "$TRACE_ID" =~ ^[0-9a-f]{32}$ ]]; then pass "pay accepted for booking $BOOKING, trace id $TRACE_ID"
else fail "the gateway sent no X-Trace-Id header"; exit 1; fi

# ---------------------------------------------------------------- 2. confirmed

say "2. The booking is confirmed (payment travelled through Kafka and back)"
status=""
for _ in $(seq 1 30); do
  call GET "/api/booking/bookings/$BOOKING"
  status=$(jq -r '.status' "$BODY")
  [ "$status" = CONFIRMED ] && break
  sleep 2
done
[ "$status" = CONFIRMED ] && pass "booking $BOOKING is CONFIRMED" || fail "booking $BOOKING is $status, not CONFIRMED"

# ---------------------------------------------------------------- 3. one trace in Zipkin

say "3. Zipkin shows the whole journey as ONE trace"
TRACE=$(mktemp); trap 'rm -f "$BODY" "$HEADERS" "$TRACE"' EXIT
want_services="api-gateway booking-service payment-service notification-service"
complete=""
# Spans are sent in the background, and the email is sent last: give it up to a minute.
for _ in $(seq 1 30); do
  if curl -fsS "$ZIPKIN_URL/api/v2/trace/$TRACE_ID" -o "$TRACE" 2>/dev/null; then
    complete=yes
    for s in $want_services; do
      jq -e --arg s "$s" 'any(.[]; .localEndpoint.serviceName == $s)' "$TRACE" >/dev/null || complete=""
    done
    jq -e 'any(.[]; .localEndpoint.serviceName == "notification-service" and .kind == "CONSUMER")' "$TRACE" >/dev/null || complete=""
    [ -n "$complete" ] && break
  fi
  sleep 2
done

if [ -f "$TRACE" ] && jq -e 'type == "array" and length > 0' "$TRACE" >/dev/null 2>&1; then
  echo "  spans in trace $TRACE_ID: $(jq length "$TRACE")"
  jq -r 'sort_by(.timestamp) | .[] | "    \(.localEndpoint.serviceName) \t\(.kind // "-") \t\(.name)"' "$TRACE"
  for s in $want_services; do
    jq -e --arg s "$s" 'any(.[]; .localEndpoint.serviceName == $s)' "$TRACE" >/dev/null \
      && pass "$s is in the trace" || fail "$s is missing from the trace"
  done
  jq -e 'any(.[]; .name == "outbox publish")' "$TRACE" >/dev/null \
    && pass "the outbox step is in the trace (the trace survived the outbox)" || fail "no outbox publish span"
  producers=$(jq '[.[] | select(.kind == "PRODUCER")] | length' "$TRACE")
  consumers=$(jq '[.[] | select(.kind == "CONSUMER")] | length' "$TRACE")
  [ "$producers" -ge 3 ] && [ "$consumers" -ge 3 ] \
    && pass "Kafka hops are linked: $producers sends, $consumers receives" \
    || fail "expected at least 3 Kafka sends and 3 receives, got $producers and $consumers"
else
  fail "Zipkin has no trace $TRACE_ID"
fi
echo "  open it: $ZIPKIN_URL/zipkin/traces/$TRACE_ID"

# ---------------------------------------------------------------- 4. logs, metrics, dashboard

say "4. Logs, metrics and dashboard"
# Every service logs one JSON object per line, with the same fields.
for s in api-gateway auth-service catalog-service booking-service payment-service notification-service; do
  line=$(docker compose logs --no-color --no-log-prefix "$s" 2>/dev/null | grep '^{' | tail -1 || true)
  if [ -n "$line" ] && jq -e '."@timestamp" and .log.level and .service.name and .message' >/dev/null 2>&1 <<<"$line"; then
    pass "$s logs structured JSON"
  else fail "$s: last log line is not the expected JSON"; fi
done
# The services that log something while handling this booking put its trace id in the line.
# (The gateway and booking-service log nothing for a normal booking, so they are not expected here.)
for s in payment-service notification-service; do
  line=$(docker compose logs --no-color --no-log-prefix "$s" 2>/dev/null | grep -F "$TRACE_ID" | grep '^{' | head -1 || true)
  if [ -n "$line" ] && [ "$(jq -r '.traceId' <<<"$line")" = "$TRACE_ID" ]; then
    pass "$s log line for this booking carries traceId $TRACE_ID"
  else fail "$s: no JSON log line with traceId $TRACE_ID"; fi
done

# Prometheus scrapes every 15 s; right after startup a service may not have been asked yet.
up=0; total=0
for _ in $(seq 1 30); do
  curl -fsS "$PROMETHEUS_URL/api/v1/targets" -o "$BODY" 2>/dev/null || { sleep 2; continue; }
  up=$(jq '[.data.activeTargets[] | select(.health == "up")] | length' "$BODY")
  total=$(jq '.data.activeTargets | length' "$BODY")
  [ "$up" = 6 ] && break
  sleep 2
done
if [ "$total" -gt 0 ]; then
  [ "$up" = 6 ] && [ "$total" = 6 ] && pass "Prometheus scrapes all 6 services" \
    || fail "Prometheus: $up of $total targets up: $(jq -r '[.data.activeTargets[] | select(.health != "up") | .labels.instance + " " + .lastError] | join("; ")' "$BODY")"
else
  fail "Prometheus is not answering at $PROMETHEUS_URL"
fi
# This booking must show up in the business metrics (after the next scrape).
for metric in 'seatflow_bookings_held_total' 'seatflow_bookings_finished_total{outcome="confirmed"}' \
              'seatflow_payments_total{outcome="succeeded"}' 'seatflow_outbox_pending'; do
  found=""
  for _ in $(seq 1 25); do
    if curl -fsS -G "$PROMETHEUS_URL/api/v1/query" --data-urlencode "query=sum($metric)" -o "$BODY" 2>/dev/null \
        && [ "$(jq '.data.result | length' "$BODY")" -gt 0 ]; then
      value=$(jq -r '.data.result[0].value[1]' "$BODY")
      if [[ "$metric" == seatflow_outbox_pending ]] || awk -v v="$value" 'BEGIN { exit !(v >= 1) }'; then found=$value; break; fi
    fi
    sleep 2
  done
  [ -n "$found" ] && pass "metric $metric = $found" || fail "metric $metric has no data"
done

GRAFANA_PASSWORD=${GRAFANA_ADMIN_PASSWORD:-$(grep -E '^GRAFANA_ADMIN_PASSWORD=' .env 2>/dev/null | cut -d= -f2-)}
if curl -fsS -u "admin:$GRAFANA_PASSWORD" "$GRAFANA_URL/api/dashboards/uid/seatflow-overview" -o "$BODY"; then
  pass "Grafana dashboard \"$(jq -r '.dashboard.title' "$BODY")\" is there ($GRAFANA_URL/d/seatflow-overview)"
else
  fail "Grafana dashboard seatflow-overview not found at $GRAFANA_URL"
fi

echo
if [ "$FAILURES" -eq 0 ]; then
  printf '\033[32mAll observability checks passed.\033[0m\n'
else
  printf '\033[31m%d check(s) failed.\033[0m\n' "$FAILURES"
  exit 1
fi
