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

## Services

| Service | Port | Published on host |
|---|---|---|
| api-gateway | 8080 | yes |
| auth-service | 8081 | no |
| catalog-service | 8082 | no |
| booking-service | 8083 | no |
