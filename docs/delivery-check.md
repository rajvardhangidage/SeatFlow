# Delivery check (phase 6)

Phase 6 is done when **a fresh clone can be deployed by following the README**. This is the log of
that check, done by hand on 2026-12-09, following the README's commands exactly, once with Docker
Compose and once with Kubernetes (kind).

CI repeats both on every run: the Compose smoke job uses the same commands, and the
`k8s-smoke` job (on `main` and tags) uses the same kind steps.

## Setup

| | |
|---|---|
| Machine | MacBook, Apple Silicon (arm64), macOS; Docker Desktop with 7.7 GB of memory |
| Tools | Docker 29.7.2, Compose 5.5.0, kind v0.33.0, kubectl v1.36.1 |
| Code | the phase 6 working tree before it was committed: every file a commit would contain (`git write-tree`, then `git archive`), unpacked into a new, empty folder. Git-ignored files (`.env`, keys, `target/`, `node_modules/`) were not there, exactly as in a clone |
| Not fresh | Docker's image and build cache was warm from earlier builds, so `--build` took about 30 s instead of several minutes on a new machine |

Passwords were not left at the example values: every password in `.env` and every value in
`secrets.env` was replaced with a random one, as the README asks.

## Part 1: Docker Compose

| Step (README) | Command | Result |
|---|---|---|
| Create `.env` | `cp .env.example .env`, then change the passwords | ok |
| Port in use | this Mac has MySQL installed and listening on 3306, so `MYSQL_HOST_PORT=3307` in `.env`, as the README says | ok |
| Start | `docker compose up --build -d --wait --wait-timeout 420` | all containers healthy in 31 s |
| Health | `curl http://localhost:8080/actuator/health` | `{"status":"UP"}` |
| App | `curl http://localhost:3000/` | `<title>SeatFlow · Gaming Zone Booking</title>` |
| Trace check | `scripts/trace-check.sh` | **all passed** (13 s) |
| Resilience check | `scripts/resilience-check.sh` | **all passed** (38 s) |
| Non-root | `docker compose exec <name> id` | services `uid=10001(app)`, frontend `uid=101(nginx)` |
| Stop | `docker compose down -v` | ok |

Trace check (abridged): one booking is one trace of 12 spans across all four services.

```
1. Book and pay through the gateway
  PASS pay accepted for booking 1, trace id 6b19372201ce1437272726bb7609db2b
2. The booking is confirmed (payment travelled through Kafka and back)
  PASS booking 1 is CONFIRMED
3. Zipkin shows the whole journey as ONE trace
    api-gateway           SERVER    http post /api/booking/**
    api-gateway           CLIENT    http post
    booking-service       SERVER    http post /api/booking/bookings/{id}/pay
    booking-service       PRODUCER  outbox publish
    booking-service       PRODUCER  payment.requested send
    payment-service       CONSUMER  payment.requested process
    payment-service       PRODUCER  outbox publish
    payment-service       PRODUCER  payment.succeeded send
    booking-service       CONSUMER  payment.succeeded process
    booking-service       PRODUCER  outbox publish
    booking-service       PRODUCER  booking.confirmed send
    notification-service  CONSUMER  booking.confirmed process
  PASS the outbox step is in the trace (the trace survived the outbox)
  PASS Kafka hops are linked: 6 sends, 3 receives
4. Logs, metrics and dashboard
  PASS all 6 services log structured JSON; payment and notification lines carry the trace id
  PASS Prometheus scrapes all 6 services
  PASS seatflow_bookings_held_total = 1, bookings_finished{confirmed} = 1, payments{succeeded} = 1, outbox_pending = 0
  PASS Grafana dashboard "SeatFlow overview" is there
All observability checks passed.
```

Resilience check (abridged):

```
A. payment-service is down
  PASS browse, see stations, hold (201), pay accepted (202); booking waits in PAYMENT_PROCESSING
  PASS booking CONFIRMED after payment-service came back, exactly one payment
B. catalog-service is down
  PASS browse zones -> 503 in 0.52 s, clear message, Retry-After: 10
  PASS an already opened slot can still be viewed (200) and held (201)
  PASS an unknown slot -> 503 in 0.01 s (circuit breaker open)
  (gateway reaches /api/catalog/zones again after 0 s)
C. Redis is down
  PASS browse zones and slots straight from MySQL (200), log in, hold (201)
D. Rate limit on login
  PASS login attempt 11 in a minute got 429, Retry-After: 6
All resilience checks passed.
```

## Part 2: Kubernetes (kind)

| Step (README) | Command | Result |
|---|---|---|
| Cluster | `kind create cluster --config k8s/kind/cluster.yaml` | 8 s |
| Ingress controller | `kubectl apply -f k8s/kind/traefik.yaml`, `rollout status` | ready in 27 s |
| Images | `docker compose build`, then `kind load docker-image` for all 7 | 22 s |
| Secrets | copy `secrets.env.example` to `secrets.env`, change every value; `openssl genpkey ... jwt-private-key.pem` | ok |
| Deploy | `kubectl apply -k k8s/overlays/local` | ok |
| Wait | `kubectl -n seatflow wait --for=condition=Available deploy --all --timeout=600s` | **timed out the first time**, see below. Ran again: all available |
| Smoke test | `scripts/k8s-smoke.sh` | **all passed** |

Why the first wait timed out: the new kind node had to download the MySQL, Kafka, Redis, Mailpit,
Zipkin, Prometheus and Grafana images from Docker Hub. The node downloads one image at a time, and
during this run Docker Hub was slow, so MySQL's image waited 11 minutes in the queue (the download
itself took 12 s). Every service waited for MySQL, as it should. Once MySQL started, it was ready
8 s later and every service 16 s after that, with no restarts. On a slow connection, run the wait
command again. In other runs the same step took 96 s and 217 s.

```
1. Every pod is Ready
  PASS kafka-topics Job completed
  PASS all Deployments and StatefulSets are available
2. Only the frontend and the API are reachable from outside
  PASS every Service is ClusterIP (internal)
  PASS GET / serves the frontend
  PASS GET /api/catalog/slots reaches the gateway (616 slots)
  PASS /actuator/prometheus does not expose metrics (200)
  PASS /api/actuator/prometheus does not expose metrics (401)
3. Book and pay through the Ingress
  PASS registered and got a token
  PASS held station 1 in slot 1 (booking 1)
  PASS payment accepted
  PASS booking is CONFIRMED (payment went through Kafka and back)
  PASS confirmation email arrived: "Booking confirmed: Neon Arena - ticket SF-KX88ZRPP"
4. Nothing restarted during the test
  PASS no restarts while in use (0 during startup)
All Kubernetes checks passed.
```

Pods after the test: all 14 long-running pods `1/1 Running` with **0 restarts**. The
`kafka-topics` Job is `Completed` after 6 retries while Kafka was still downloading (retrying is
its design). All 14 Services are `ClusterIP`; only the Ingress is reachable from outside. The kind
node used 5.1 GB of 7.7 GB with the observability stack included.

## Other checks in phase 6

| Check | Result |
|---|---|
| `./mvnw verify` | 209 tests, 0 failures, 0 errors, 0 skipped |
| Frontend `npm test`, `npm run build` | 28 tests passed, build ok |
| Trivy, all 7 images (fixable CRITICAL/HIGH) | 0 findings |
| Trivy, repository (npm packages and secrets) | 0 findings. It does fail on a private key in the folder: tested with the git-ignored `jwt-private-key.pem` |
| actionlint on `.github/workflows/ci.yml` | no errors |
| Both Kustomize overlays build | ok |

## Problems found by this check, and fixed

Every problem below was found by running the README's steps; the logs above are from after the fixes.

| Found | Cause | Fix |
|---|---|---|
| Components (MySQL, Kafka, ...) landed in the `default` namespace | a base's `namespace:` does not reach components | `namespace: seatflow` in the overlays too |
| gateway and catalog crashed: `REDIS_PORT` not a number | Kubernetes adds `REDIS_PORT=tcp://...` for every Service | `enableServiceLinks: false` in every pod |
| 7 HIGH CVEs in the Java images, about 30 in the frontend image | glibc and Alpine packages newer than the base images; lz4-java and snappy-java in kafka-clients; nginx 1.30.6 | OS updates at build time; lz4/snappy versions raised in the root pom; nginx 1.31.2 |
| The Trivy repository scan crashed (Maven Central answered 429) | Trivy looks up parent poms online | `--offline-scan`; the Java libraries are checked in the image scan |
| MySQL, Mailpit reachable from the local network | Compose published them on all addresses | bound to 127.0.0.1 |
| Each service restarted about 5 times, startup 217 s | services started before MySQL and exited | init container that waits for MySQL; now 0 restarts |
| MySQL restarted once during its first start | the init script, mounted from a ConfigMap without execute permission, was *sourced* by MySQL's entrypoint, and its `set -u` broke the entrypoint | ConfigMap mounted with `defaultMode: 0555`; MySQL also got a startup probe so liveness cannot kill it while it initialises |
| Resilience check failed once in 5 runs: right after catalog-service was back, the gateway answered 503 for a moment | a short gap between "healthy" and "the gateway reaches it again"; root cause not found | the script now waits until the gateway reaches the catalog again before the next section, and prints how long that took (0 s in every run since). The assertions are unchanged |
| `cp -n` returns exit 1 on macOS when `.env` exists | `cp` behaviour | README uses `[ -f .env ] \|\| cp .env.example .env` |

## Not proven by this check

- **CI on GitHub.** The workflow passes actionlint, but the new jobs (Trivy, `k8s-smoke`,
  `publish`) have not run on GitHub yet: that happens on the first push of this work to `main`.
- **Published images.** The amd64 + arm64 images reach GHCR only from CI (push to `main` or a
  `v*` tag). After the first publish, each package must be made public once in GitHub's settings.
- **A really new machine.** Docker's build cache was warm, and the check ran on macOS only.
