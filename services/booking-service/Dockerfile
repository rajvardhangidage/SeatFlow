# Build context is the repo root (see docker-compose.yml), because the module
# needs the parent POM and the Maven wrapper.

# --- Stage 1: build the jar with the full JDK ---
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
COPY services/ services/
# The cache mount keeps downloaded dependencies between builds.
# Tests are skipped here: they need Docker (Testcontainers) and run in CI instead.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -pl services/booking-service -am package -DskipTests

# --- Stage 2: run it on a small JRE image, as a non-root user ---
FROM eclipse-temurin:21-jre
RUN useradd --system --create-home app
USER app
WORKDIR /app
COPY --from=build /workspace/services/booking-service/target/booking-service-*.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
