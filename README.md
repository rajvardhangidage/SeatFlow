# SeatFlow

Microservices gaming zone booking platform: browse zones and games, hold stations (PC, console, VR, arcade) for a one-hour slot, pay and get a booking pass.

## Prerequisites

- JDK 21 (Temurin)
- Docker Desktop, with access to the folder this repo is in
- Git

## Run locally

```sh
cp .env.example .env              # then change the passwords
docker compose up --build         # MySQL + all services
curl http://localhost:8080/actuator/health
```

The MySQL init script only runs when its data volume is first created.
To start from an empty database: `docker compose down -v`.

If port 3306 or 8080 is already in use on your machine, change
`MYSQL_HOST_PORT` or `GATEWAY_HOST_PORT` in `.env`.

## Build and test

```sh
./mvnw verify                                  # all modules; needs Docker for Testcontainers
./mvnw -pl services/auth-service -am verify    # one service
```

## Resilience check (phase 4)

With the stack running, this stops payment-service, catalog-service and Redis one at a time and
checks what a user sees, then checks the login rate limit. It starts everything again at the end.

```sh
docker compose up -d --build --wait
scripts/resilience-check.sh      # needs curl and jq
```

What to expect when something is down:

| Down | What users see |
|---|---|
| payment-service | Browsing and holds work. Pay is accepted and the booking shows "payment processing" until payment-service is back. If that takes longer than the hold, nothing is charged and the stations are released. |
| catalog-service | Catalog pages answer at once with "The catalog is temporarily unavailable". Slots booking-service already knows can still be viewed and held. |
| Redis | Everything works, a little slower (no cache) and without rate limits. |

Rate limits (per minute unless noted): login 10 per IP, register 5 per hour per IP, refresh 30 per IP,
holds 20 per user, pay 10 per user. Over the limit you get 429 with `Retry-After`.
Set `RATE_LIMITS_ENABLED=false` in `.env` only for local load tests.

## Services

| Service | Port | Published on host |
|---|---|---|
| api-gateway | 8080 | yes |
| auth-service | 8081 | no |
| catalog-service | 8082 | no |
| booking-service | 8083 | no |
| payment-service | 8084 | no |
| notification-service | 8085 | no |
| redis | 6379 | no |
| zipkin (traces) | 9411 | http://localhost:9411 (this machine only) |
| prometheus (metrics) | 9090 | http://localhost:9090 (this machine only) |
| grafana (dashboard) | 3000 | http://localhost:3001, user `admin`, password from `.env` (this machine only) |
