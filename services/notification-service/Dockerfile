# syntax=docker/dockerfile:1
# Build context is the repo root (see docker-compose.yml): the module needs the parent POM and the
# Maven wrapper. All six service Dockerfiles are the same apart from the service name and ports.

# --- Stage 1: build the jar with the full JDK ---
# $BUILDPLATFORM = the CPU of the machine doing the build. A jar is the same on every CPU, so when CI
# builds images for amd64 AND arm64, Maven runs once, natively, instead of under slow emulation.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21.0.13.1_2-jdk-resolute AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
COPY services/ services/
# The cache mount keeps downloaded dependencies between builds.
# Tests are skipped here: they need Docker (Testcontainers) and run in CI instead.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -pl services/notification-service -am package -DskipTests

# --- Stage 2: run it on the JRE only (no compiler, no Maven), as a non-root user ---
# Exact version pinned: every build gets the same base. (Includes curl, used by the Compose health checks.)
FROM eclipse-temurin:21.0.13.1_2-jre-resolute
# Install the OS security fixes published since the base image was built (Trivy fails the build on
# fixable HIGH/CRITICAL issues). Trade-off: two builds a week apart may get different patch levels.
RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/*
# A fixed numeric user id: Kubernetes can only verify "not root" (runAsNonRoot) for a number.
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# Owned by root and only readable by the app user: the running app cannot change its own code.
COPY --from=build /workspace/services/notification-service/target/notification-service-*.jar app.jar
USER 10001:10001
# 8085: the API. 9085: actuator (health, Prometheus metrics), for the cluster only.
EXPOSE 8085 9085
# Size the heap from the container's memory limit (not the whole machine's), and stop on
# OutOfMemoryError so Docker/Kubernetes restart a clean process instead of a half-broken one.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
