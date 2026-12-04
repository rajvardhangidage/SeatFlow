# SeatFlow: project plan

Event and movie ticket booking platform, built as microservices.

## 1. Goal and scope

**Customer:** register, browse events and shows, pick seats, hold them, pay, receive a ticket, view and cancel bookings.
**Admin:** manage venues, seat layouts, events and shows; view bookings.
**Out of scope:** native mobile apps, real money, multiple currencies, recommendations.

**The one rule that must never break:** a seat in a show is sold to at most one booking.

## 2. Tech stack

| Area | Choice | Added in phase |
|---|---|---|
| Language | Java 21 | 0 |
| Framework | Spring Boot 4.1.x (pinned 4.1.3), Spring Data JPA | 0 |
| Security | Spring Security | 1 |
| Gateway | Spring Cloud Gateway (Spring Cloud 2025.1.x, currently 2025.1.5) | 1 |
| Build | Maven multi-module | 0 |
| Database | MySQL 8, Flyway | 0 |
| Frontend | React, Vite, Tailwind CSS, React Router | 1 |
| Testing | JUnit, Testcontainers | 0 |
| Testing | Mockito, Vitest | 1 |
| Local run | Docker Compose, one Dockerfile per service | 0 |
| CI | GitHub Actions | 0 |
| Payments | Mock provider, then Razorpay test mode | 2 |
| Messaging | Apache Kafka | 3 |
| Resilience and cache | Resilience4j, Redis | 4 |
| Observability | Micrometer Tracing, Zipkin, Prometheus, Grafana | 5 |
| Deployment | Kubernetes (local) | 6 |

Spring Boot and Spring Cloud versions must be compatible. Check the official matrix before pinning patch versions.

Decisions made in phase 0 planning (2026-12-04):
- Stay on Boot 4.1.x although 4.2.0 is out, because 4.1.x pairs with Spring Cloud 2025.1.x.
- JUnit and Testcontainers move to phase 0 so the services' startup and database health are tested against a real MySQL.
- Spring Security moves to phase 1, where there is something to protect.
- Each service gets a simple Dockerfile in phase 0 so `docker compose up` runs the whole stack. Phase 6 covers publishing and hardening images.

## 3. Services

| Service | Port | Owns |
|---|---|---|
| api-gateway | 8080 | Routing, token check, CORS (no database) |
| auth-service | 8081 | Users, roles, refresh tokens |
| catalog-service | 8082 | Venues, seat layouts, events, shows |
| booking-service | 8083 | Seat availability per show, holds, bookings |
| payment-service | 8084 | Payments, refunds |
| notification-service | 8085 | Emails, delivery log (added in phase 3) |

No service discovery or config server at the start. Compose service names and environment variables are enough.

## 4. Database

One MySQL container, one schema and one database user per service. No service reads another's schema, and there are no foreign keys across schemas.

| Schema | Main tables |
|---|---|
| auth_db | users, refresh_tokens |
| catalog_db | venues, seats, events, shows, show_prices |
| booking_db | show_seats, bookings, booking_seats |
| payment_db | payments, refunds |
| notification_db | notification_log |

Added in phase 3: `outbox_events` in each publishing service, `processed_events` in each consuming service.

Key design points:
- `show_seats(show_id, seat_id, status, booking_id, hold_expires_at, price)` with a unique key on `(show_id, seat_id)`.
- Status moves `AVAILABLE -> HELD -> BOOKED`. An expired or cancelled hold returns to `AVAILABLE`.
- Holds live in MySQL, using row locks taken in seat id order. Redis is not the source of truth.
- Money is stored as `DECIMAL`, times in UTC.

## 5. Main flow

1. Customer selects seats. booking-service holds them for 10 minutes and creates a `PENDING_PAYMENT` booking.
2. Customer pays through payment-service.
3. On success the booking becomes `CONFIRMED` and the seats `BOOKED`.
4. On failure or timeout the booking is `CANCELLED` or `EXPIRED` and the seats are released.
5. If payment succeeds after the hold has expired, the payment is refunded.

Phases 1 and 2 use REST between services. Phase 3 moves steps 3 to 5 to Kafka events (`payment.succeeded`, `payment.failed`, `booking.confirmed`, `booking.cancelled`).

## 6. Phases

| Phase | Build | Done when |
|---|---|---|
| 0. Setup | Repo, modules, Compose with MySQL, CI, health checks | `docker compose up` starts and CI passes |
| 1. Core | Gateway, auth, catalog, seat holds, React pages | A user can log in, browse and hold seats through the gateway |
| 2. Booking correctness | Payment, confirmation, expiry, cancellation, refund | 50 parallel requests for one seat give exactly one success |
| 3. Kafka | Events, outbox, idempotent consumers, retries, dead-letter topic, notifications | Stopping a consumer and restarting it loses and duplicates nothing |
| 4. Resilience | Timeouts, circuit breakers, Redis caching, rate limiting | With payment-service down, browsing still works and errors are clear |
| 5. Observability | Tracing, metrics, dashboards, structured logs | One booking can be followed across services in Zipkin |
| 6. Delivery | Image publishing and hardening, Kubernetes manifests, README, demo video | A fresh clone can be deployed by following the README |

Tag each finished phase (`v0.1`, `v0.2`, ...).

## 7. Execution

1. Install JDK 21, Node.js LTS, Docker Desktop, Git and Claude Code.
2. Create an empty GitHub repo named `seatflow` and clone it.
3. Put `PLAN.md` and `CLAUDE.md` in its root and commit them.
4. Run `claude` in that folder and work through the prompts below, one at a time.

**Start of every phase**
> Read PLAN.md and CLAUDE.md. Plan phase N only: tasks, files, APIs, tables and tests. List open questions. Do not write code until I approve.

**Phase 0, after approving the plan**
> Implement phase 0. Check the current compatible Spring Boot and Spring Cloud versions first. Run the build and Docker Compose, and show me the results.

**Each later task**
> Implement the next task from the approved plan, with tests. Run them. Then explain what you changed and why.

**End of every phase**
> Review phase N against its "Done when" line. Run all tests, update the README, and list weaknesses. Then ask me 5 interview questions about it, one at a time.

Before moving on, run the app yourself, read the main code paths and answer those questions without help.
