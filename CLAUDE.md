# SeatFlow

Microservices ticket booking platform. `PLAN.md` is the source of truth for scope, services, data and phases.

## Working rules
- Work only on the current phase. Do not add technology from a later phase.
- Plan first and wait for approval before writing code for a phase.
- If something in PLAN.md is wrong or unclear, say so and ask. Update PLAN.md when a decision changes.
- I am a fresher learning this. Explain trade-offs in plain language.
- When I ask to write a piece myself, give hints and review it instead of writing it.

## Layout
- `services/<name>/` one Spring Boot app per service
- `frontend/` React app
- `docker-compose.yml`, `.github/workflows/`, `docs/`

## Architecture rules
- Each service owns its schema. No cross-schema queries or shared entity classes.
- The browser talks only to the gateway.
- auth-service signs JWTs with a private key; other services verify with the public key and enforce their own authorization.
- Schema changes go through new Flyway migrations. Never edit an applied one.
- Never trust prices, user ids or payment status sent by the browser.
- Every call to another service has a timeout.
- Operations that may be retried must be idempotent.

## Code and tests
- Controller, service, repository layers; DTOs at the API boundary; one error response format.
- Every feature has unit tests; database and messaging behaviour has Testcontainers tests.
- Run the tests before saying a task is done. Report failures honestly.
- Never delete or weaken a test to make the build pass.

## Git
- One feature per branch, small commits, messages that say what changed and why.
- Never commit secrets. Keep `.env` ignored and `.env.example` up to date.

## Commands
Add build, test and run commands here once phase 0 creates them.
