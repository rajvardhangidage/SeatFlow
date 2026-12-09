# Demo script

A walkthrough for recording a demo video, about 10-12 minutes. Each part says what to show and what
to say. Times are rough.

## Before recording

- Start from a clean stack, so the numbers on screen are small and readable:
  ```sh
  docker compose down -v
  [ -f .env ] || cp .env.example .env
  docker compose up --build -d --wait --wait-timeout 420
  ```
- Open these tabs, in this order:
  1. http://localhost:3000 (the app)
  2. http://localhost:8025 (Mailpit)
  3. http://localhost:9411 (Zipkin)
  4. http://localhost:3001/d/seatflow-overview (Grafana; log in as `admin` with
     `GRAFANA_ADMIN_PASSWORD` from `.env`)
  5. GitHub, the repository's Actions tab, showing the last green run
- Have a terminal open in the repo folder, with a large font.
- Use a second browser profile (or a private window) for the "two people, one station" part.
- Do not show `.env` on screen.

## 1. What it is (1 min)

Show the README's architecture diagram.

> "SeatFlow books gaming stations (PCs, consoles, VR rigs) in one-hour slots. It is six Spring Boot
> services behind a gateway, with a React frontend. Each service owns its own database schema.
> Payments and notifications go through Kafka. The one rule that must never break: a station in a
> slot is booked once."

## 2. Book a station (2 min)

In the app tab:

1. **Register** a new customer account.
2. **Zones**, then pick a zone, then pick a slot.
3. Select two stations and click **Hold & continue**.
   > "The stations are now held for 10 minutes. Nobody else can take them."
4. On the checkout page, click **Pay**.
   > "The gateway answers at once with 202 Accepted. The payment happens in the background,
   > through Kafka. The page polls until the booking changes."
5. The status turns **CONFIRMED**. Open **My bookings** to show the booking pass.
6. Switch to **Mailpit**: the confirmation email with the ticket code.

## 3. Correctness: two people, one station (1 min)

1. In the second browser window, log in as a different user and open the same slot.
   > "The stations I just booked show as taken."
2. Pick one free station in both windows and click **Hold & continue** in both, quickly.
   > "One gets it, the other is told 'Just taken by someone else: <station>. Please pick other
   > stations.' A database row lock decides, not luck. In CI, 50 parallel requests for one
   > station give exactly one success."

## 4. When payment fails (1 min)

1. Hold another station, and on checkout tick **Demo: make this payment fail**, then click **Pay**.
2. The booking ends as **CANCELLED** (reason: payment failed) and the station is free again.
   > "A failed payment releases the stations. If a payment arrives after the hold expired, the
   > booking is not confirmed and the money is refunded automatically."

## 5. Follow one booking across the system (2 min)

1. In the app, open the browser's developer tools, Network tab, and click **Pay** on a new booking.
   Show the `X-Trace-Id` response header on the pay request.
2. Paste the id into **Zipkin** (search box, top right).
   > "This is one booking, as one trace: gateway, booking-service, the outbox, Kafka,
   > payment-service, back through Kafka to booking-service, and the notification email. The trace
   > survives the outbox because the outbox row stores the trace context with the event."
3. In the terminal:
   ```sh
   docker compose logs payment-service | grep <trace id>
   ```
   > "Every log line is JSON and carries the same trace id, so one id finds everything."

## 6. Metrics (1 min)

Switch to **Grafana**, "SeatFlow overview".

> "Bookings held and confirmed, payments by outcome, request rate, errors and 95th-percentile
> latency per service, the outbox backlog, Kafka consumer lag and the circuit breaker's state.
> Prometheus scrapes each service on an internal management port that is never public."

## 7. Something breaks (2 min)

```sh
docker compose stop payment-service
```

1. Book and pay in the app.
   > "Pay is still accepted. The request waits in Kafka and the booking shows 'payment
   > processing'."
2. ```sh
   docker compose start payment-service
   ```
   Within a few seconds the booking is **CONFIRMED**, with exactly one payment.
3. Optional, faster: run the whole check script, which does this for payment, catalog and Redis.
   ```sh
   scripts/resilience-check.sh
   ```

## 8. Delivery (1-2 min)

1. Show the **GitHub Actions** run.
   > "Every pull request runs the backend and frontend tests, including tests against a real MySQL
   > and Kafka in containers, a Trivy security scan that fails on any fixable serious vulnerability
   > or committed secret, and the whole stack in Docker Compose with the trace and resilience
   > checks. On main, it also deploys to a Kubernetes cluster (kind), books through the Ingress, and
   > only then publishes the images, for Intel and ARM, to GitHub's registry."
2. Show `k8s/` in the editor: `base`, `components`, `overlays`.
   > "The same system on Kubernetes: non-root containers with read-only filesystems, probes, resource
   > limits, secrets kept out of git, and only the Ingress reachable from outside."
3. Optional, if a kind cluster is running: `kubectl -n seatflow get pods`, then the app at
   http://seatflow.localtest.me.

## 9. Close (30 s)

> "Known limits are in the README: single-instance MySQL and Kafka, no HTTPS, simulated payments.
> The code, the plan and the checks are all in the repository."

## If something goes wrong while recording

| Problem | Fix |
|---|---|
| A container is not healthy | `docker compose ps`, then `docker compose logs <name>` |
| "Too many requests" on login | the rate limit: wait a minute, or set `RATE_LIMITS_ENABLED=false` in `.env` for the recording and restart the gateway |
| No email in Mailpit | `docker compose logs notification-service` |
| Zipkin finds no trace | wait a few seconds; spans are sent in the background |
