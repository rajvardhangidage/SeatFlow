# SeatFlow

A gaming zone booking platform built as microservices. Customers browse zones and games, pick
stations (PC, console, VR rig, arcade machine) for a one-hour slot, hold them, pay, and get a
booking pass by email. Admins manage zones, stations, games and slots.

It is a learning project: payments are simulated and no real money moves. It is built to show how
a booking system stays correct with several services, a message broker and failures along the way.
**A station in a slot is booked at most once**, even with 50 people clicking at the same moment.

## Architecture

```mermaid
flowchart LR
  browser([Browser])
  subgraph edge[Public]
    fe[frontend<br/>React + nginx]
    gw[api-gateway<br/>routing, JWT check,<br/>rate limits]
  end
  subgraph svc[Services: each owns its own database schema]
    auth[auth-service<br/>users, tokens]
    cat[catalog-service<br/>zones, games, slots]
    book[booking-service<br/>holds, bookings]
    pay[payment-service<br/>payments, refunds]
    notif[notification-service<br/>emails]
  end
  mysql[(MySQL<br/>5 schemas)]
  kafka{{Kafka}}
  redis[(Redis<br/>cache, rate limits)]
  mail[Mailpit<br/>SMTP]

  browser --> fe
  browser -->|/api| gw
  fe -->|/api| gw
  gw --> auth & cat & book
  gw --> redis
  book -->|REST, circuit breaker| cat
  cat --> redis
  book <-->|events| kafka
  pay <-->|events| kafka
  kafka -->|events| notif
  notif --> mail
  auth & cat & book & pay & notif --> mysql
```

- The browser only talks to the frontend and the gateway. Every other service is internal.
- auth-service signs JWTs with a private key. Each service checks them with the public key and
  decides for itself what the user may do.
- Each service has its own schema and database user. No service reads another one's tables.
- Every service exposes health and Prometheus metrics on a separate management port (9080-9085),
  which is never published or routed. Traces go to Zipkin, metrics to Prometheus and Grafana.

## A booking, step by step

```mermaid
sequenceDiagram
  autonumber
  actor U as Customer
  participant G as api-gateway
  participant B as booking-service
  participant K as Kafka
  participant P as payment-service
  participant N as notification-service
  U->>G: POST /api/booking/holds (stations, slot)
  G->>B: forward (JWT checked)
  B-->>U: 201 booking PENDING_PAYMENT, stations HELD for 10 min
  U->>G: POST /api/booking/bookings/{id}/pay (Idempotency-Key)
  G->>B: forward
  B->>B: PAYMENT_PROCESSING + outbox row (same DB transaction)
  B-->>U: 202 Accepted (the browser polls the booking)
  B->>K: payment.requested (outbox publisher)
  K->>P: payment.requested
  P->>P: charge (simulated) + outbox row
  P->>K: payment.succeeded
  K->>B: payment.succeeded
  B->>B: CONFIRMED, stations BOOKED + outbox row
  B->>K: booking.confirmed
  K->>N: booking.confirmed
  N->>U: email with the booking pass
```

- **Outbox:** a service never sends to Kafka directly from a request. It saves the event in its own
  database in the same transaction as the change, and a publisher sends it afterwards. So an event
  is never lost and never sent for a change that was rolled back.
- **Idempotent consumers:** every event has an id. Consumers record the ids they have handled, so a
  message delivered twice does its work once.
- **Failures:** a message that keeps failing is retried 3 times, then parked on `<topic>.DLT`. If a
  payment succeeds after the hold expired, the booking is not confirmed and the payment is refunded.
- One trace follows the whole journey, through the outbox and Kafka, in Zipkin.

## What you need

| Tool | For | Version used |
|---|---|---|
| Git | cloning | any |
| Docker Desktop (or Docker Engine with Compose v2) | running everything | Compose 2.20+ (for `--wait`) |
| JDK 21 | building and running the tests | Temurin 21 |
| Node.js 22 | only for frontend development and tests | 22 LTS |
| curl, jq | the check scripts | any |
| kind, kubectl | only for Kubernetes | kind 0.33, kubectl 1.30+ |

Give Docker at least **8 GB of memory** (Docker Desktop: Settings, Resources). The full stack uses
about 5 GB.

## Run it with Docker Compose

```sh
git clone https://github.com/rajvardhangidage/SeatFlow.git
cd SeatFlow
cp .env.example .env                                  # then change the passwords in .env
docker compose up --build -d --wait --wait-timeout 420
curl http://localhost:8080/actuator/health            # {"status":"UP"}
```

The first build downloads dependencies and takes several minutes. `--wait` returns once every
container is healthy. Then open **http://localhost:3000**.

- Sample zones, games and slots are created at startup (`CATALOG_SEED_ENABLED=true`).
- Register a customer account in the app, or log in as the admin from `ADMIN_EMAIL` /
  `ADMIN_PASSWORD` in `.env` to open `/admin`.
- Emails (the booking passes) arrive in Mailpit at http://localhost:8025.

```sh
docker compose logs -f booking-service   # follow one service's logs (JSON)
docker compose down                      # stop, keep the data
docker compose down -v                   # stop and wipe all data (the database starts empty again)
```

**If `docker compose up` fails with "port is already allocated" or "address already in use"**,
something else on your machine uses that port, often a MySQL installed directly on the computer
(port 3306). Change `MYSQL_HOST_PORT` (for example to `3307`), `GATEWAY_HOST_PORT`,
`FRONTEND_HOST_PORT` or `MAILPIT_UI_HOST_PORT` in `.env` and run the command again.

The MySQL init script only runs when its data volume is first created. If you change the database
passwords in `.env` after the first start, run `docker compose down -v` once (this wipes the data).

### Ports and URLs (Compose)

| What | URL | Notes |
|---|---|---|
| App (frontend) | http://localhost:3000 | nginx; forwards `/api` to the gateway |
| API gateway | http://localhost:8080 | the only API entry point |
| Swagger UI | http://localhost:8080/swagger-ui.html | all services' APIs through the gateway |
| Mailpit | http://localhost:8025 | every email the system sends |
| Grafana | http://localhost:3001 | user `admin`, password `GRAFANA_ADMIN_PASSWORD` from `.env` |
| Zipkin | http://localhost:9411 | traces |
| Prometheus | http://localhost:9090 | metrics |
| MySQL | localhost:3306 | for a database client; user `root` |

MySQL, Mailpit, Grafana, Zipkin and Prometheus listen on this machine only (127.0.0.1); the app
and the gateway can also be reached from your local network (for example from a phone). Internal ports, not
published: auth 8081, catalog 8082, booking 8083, payment 8084, notification 8085, their management
ports 9081-9085, Redis 6379, Kafka 9092.

## Run the tests

```sh
./mvnw verify                                  # every service: unit + Testcontainers tests (needs Docker)
./mvnw -pl services/booking-service -am verify # one service
cd frontend && npm ci && npm test              # frontend
```

With the Compose stack running, these check the whole system from the outside (they need curl and jq):

```sh
scripts/trace-check.sh        # one booking is one trace across all services in Zipkin; metrics, logs, dashboard
scripts/resilience-check.sh   # stops payment, catalog and Redis one at a time and checks what users see
```

## Deploy to Kubernetes (kind)

The manifests in `k8s/` use Kustomize (built into kubectl). This runs SeatFlow on a one-node
[kind](https://kind.sigs.k8s.io) cluster on your laptop. Install kind first (`brew install kind`, or
see its website), and stop the Compose stack (`docker compose down`) to free memory.

```sh
# 1. A cluster whose ports 80/443 are forwarded to your machine, and an Ingress controller (Traefik)
kind create cluster --config k8s/kind/cluster.yaml
kubectl apply -f k8s/kind/traefik.yaml
kubectl -n traefik rollout status deploy/traefik

# 2. Build the images and copy them into the cluster
[ -f .env ] || cp .env.example .env    # Compose needs it to build, even if you only use kind
docker compose build
for s in api-gateway auth-service catalog-service booking-service payment-service notification-service frontend; do
  kind load docker-image --name seatflow "seatflow-$s:latest"
done

# 3. Secrets: never committed (both files are git-ignored)
cp k8s/overlays/local/secrets.env.example k8s/overlays/local/secrets.env   # then change every value
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out k8s/overlays/local/jwt-private-key.pem

# 4. Deploy and wait (the services wait for MySQL first: "Init:0/1" for a minute or two is normal)
kubectl apply -k k8s/overlays/local
kubectl -n seatflow wait --for=condition=Available deploy --all --timeout=600s

# 5. Check it end to end: a booking through the Ingress, its email, nothing public but the Ingress
scripts/k8s-smoke.sh
```

Open **http://seatflow.localtest.me** (`localtest.me` always points to 127.0.0.1). Swagger is at
http://seatflow.localtest.me/swagger-ui.html. The tools are not public: reach them with a port-forward.

```sh
kubectl -n seatflow port-forward svc/mailpit 8025:8025      # http://localhost:8025
kubectl -n seatflow port-forward svc/grafana 3001:3000      # http://localhost:3001 (admin / GRAFANA_ADMIN_PASSWORD)
kubectl -n seatflow port-forward svc/zipkin 9411:9411       # http://localhost:9411
kubectl -n seatflow get pods                                # what is running
kubectl -n seatflow logs deploy/booking-service             # one service's logs
kind delete cluster --name seatflow                         # remove everything
```

### How `.env` maps to Kubernetes

| In Compose (`.env`) | In Kubernetes | Who gets it |
|---|---|---|
| `MYSQL_ROOT_PASSWORD`, `*_DB_PASSWORD` | Secret `seatflow-secrets` (from `secrets.env`) | MySQL; each service gets only its own `DB_PASSWORD` |
| `INTERNAL_API_KEY` | Secret `seatflow-secrets` | gateway, catalog, booking, payment |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Secret `seatflow-secrets` | auth-service |
| `JWT_PRIVATE_KEY_PEM` (empty = new key per start) | Secret key `JWT_PRIVATE_KEY_PEM`, from `jwt-private-key.pem` (required: pods restart more often than containers) | auth-service |
| `GRAFANA_ADMIN_PASSWORD` | Secret `seatflow-secrets` | Grafana |
| `CATALOG_SEED_ENABLED`, `PAYMENT_ALLOW_SIMULATION`, `COOKIE_SECURE`, `RATE_LIMITS_ENABLED` | ConfigMap of that service (`k8s/base/apps/*.yaml`) | that service |
| `TRACING_SAMPLING`, Kafka/Redis/Zipkin addresses | ConfigMap `seatflow-common` | every service |
| `CORS_ALLOWED_ORIGINS` | gateway ConfigMap (`http://seatflow.localtest.me`) | gateway |
| `*_HOST_PORT` | not needed: only the Ingress is reachable | |

### What is in `k8s/`

| Folder | What |
|---|---|
| `base/` | namespace, the 6 services + frontend (Deployment, Service, ConfigMap), Ingress, kafka-topics Job |
| `components/infra/` | MySQL, Kafka, Redis, Mailpit. Stand-ins for managed services in a real deployment |
| `components/observability/` | Zipkin, Prometheus, Grafana (same config files as Compose) |
| `overlays/local/` | your laptop: everything; secrets from `secrets.env` + `jwt-private-key.pem` |
| `overlays/ci/` | CI: without observability (the runner has less memory) |
| `kind/` | the kind cluster config and Traefik |

Every pod runs as a non-root user with a read-only filesystem where the image allows it, no extra
Linux capabilities, resource requests and limits, and health probes (for the services: startup,
liveness and readiness on the management port).

## Images

On every push to `main` and every `v*` tag, CI publishes one image per service and one for the
frontend to GitHub's container registry, for amd64 and arm64:

```
ghcr.io/rajvardhangidage/seatflow-<api-gateway|auth-service|catalog-service|booking-service|payment-service|notification-service|frontend>
  tags: sha-<short commit>   and, for git tag v0.6.0:  0.6.0, 0.6
```

There is no `latest` tag: a deployment should always say exactly which version it runs. To use the
published images instead of local ones, remove the `images:` block from the overlay and set the tag in
`k8s/base/apps/*.yaml`. Nothing is published from pull requests.

## CI

| Job | When | What |
|---|---|---|
| Build and test (backend) | every push and PR | `./mvnw verify` |
| Build and test (frontend) | every push and PR | `npm ci`, `npm test`, `npm run build` |
| Check Kubernetes manifests | every push and PR | both overlays build; copied config files match Compose |
| Trivy scan | every push and PR | fails on fixable CRITICAL/HIGH vulnerabilities in the images and npm packages, and on any committed secret |
| Compose smoke test | every push and PR | the README's Compose commands, then the trace and resilience checks |
| Kubernetes smoke test | `main` and tags | the README's kind steps, then `scripts/k8s-smoke.sh` |
| Publish | `main` and tags, after all of the above | images to GHCR |

Dependabot proposes version updates weekly for Maven, npm, the Dockerfiles, Compose and the Actions.

## Known limits

- **Not production-ready infrastructure.** MySQL, Kafka and Redis run as single instances with no
  backups or failover. In production they would be managed services; in Kubernetes they are in
  `components/infra` so they can be left out.
- **One replica of everything.** Two copies of booking-service or payment-service would both send
  the same outbox events (consumers ignore the duplicates, so nothing breaks, but every event goes
  out twice), and both would run the hold-expiry job. Scaling out needs a lock on those jobs first.
- **No HTTPS.** Local only. Behind a real Ingress, add TLS and set `COOKIE_SECURE=true`.
- **Payments are simulated.** The "make this payment fail" checkbox exists for demos
  (`PAYMENT_ALLOW_SIMULATION`).
- **Secrets in Kubernetes are only base64-encoded**, as Kubernetes stores them. A real cluster would
  use encryption at rest and an external secret store (Vault, a cloud secret manager).
- **Traces and metrics are kept briefly:** Zipkin in memory, Prometheus 2 days.
- **Rate limit by IP** trusts `X-Forwarded-For` from private networks, so locally it can be faked.
- Images are scanned when they are built. A vulnerability published later is found on the next build.

## More

- `docs/demo-script.md`: what to show in a demo, step by step
- `docs/delivery-check.md`: a full run from a fresh clone, with its output
- `docs/versions.md`: why each version was chosen
