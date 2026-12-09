# Versions

Checked against start.spring.io on 2026-12-04.

| What | Version | Why |
|---|---|---|
| Java | 21 | LTS, the version in PLAN.md |
| Spring Boot | 4.1.3 | Latest 4.1.x. 4.2.0 is out, but 4.1.x pairs with Spring Cloud 2025.1.x |
| Spring Cloud | 2025.1.5 (from phase 1) | Supports Boot >= 4.0.0 and < 4.2.0-M1 |
| Maven | 3.10.2 (wrapper) | What start.spring.io generates |
| MySQL | `mysql:8.4.13` | 8.x LTS; exact patch pinned in phase 6. Same image in Compose, Kubernetes and Testcontainers |
| Resilience4j | 2.3.0 (from phase 4) | Managed by the Spring Cloud 2025.1.5 BOM; only `resilience4j-circuitbreaker` is used |
| Bucket4j | 8.14.0 (from phase 4) | Not managed by Boot or Spring Cloud; pinned as `bucket4j.version` in the root pom. Latest on Maven Central on 2026-12-09 |
| Lettuce | 7.5.2 (from phase 4) | Managed by Spring Boot; the gateway uses it directly for the rate-limit buckets |
| Redis | `redis:7.4.12-alpine` (from phase 4, exact patch pinned in phase 6) | Same image in Compose, Kubernetes and Testcontainers |
| Micrometer Tracing | 1.7.3 (from phase 5) | Managed by Spring Boot; Brave bridge |
| Brave | 6.3.1 (from phase 5) | Managed by Spring Boot |
| Zipkin reporter | 3.5.3 (from phase 5) | Managed by Spring Boot (`spring-boot-starter-zipkin`) |
| Micrometer / Prometheus registry | 1.17.3 (from phase 5) | Managed by Spring Boot |
| Resilience4j Micrometer | 2.3.0 (from phase 5) | Spring Cloud BOM; circuit breaker metrics |
| Zipkin server image | `openzipkin/zipkin:3.6.1` (from phase 5) | Latest on 2026-12-09 |
| Prometheus image | `prom/prometheus:v3.16.0` (from phase 5) | Latest on 2026-12-09 |
| Grafana image | `grafana/grafana:13.4.0` (from phase 5) | Latest on 2026-12-09 |
| Kafka image | `apache/kafka:3.8.1` (from phase 3) | Same image in Compose, Kubernetes (broker and topic Job) and Testcontainers |
| Java base images | `eclipse-temurin:21.0.13.1_2-jdk-resolute` (build), `21.0.13.1_2-jre-resolute` (run) (phase 6) | Exact Temurin build on Ubuntu 26.04. OS security updates installed at build time |
| Node build image | `node:22.23.5-alpine` (phase 6) | Node 22 LTS, matches CI |
| nginx image | `nginxinc/nginx-unprivileged:1.31.2-alpine` (phase 6) | Runs as uid 101 on port 8080. Mainline 1.31 because stable 1.30.6 had unfixed HIGH CVEs that 1.31.2 does not |
| Mailpit image | `axllent/mailpit:v1.34.1` (phase 6) | Was `latest` until phase 6 |
| lz4-java | 1.11.4 (phase 6) | Override in the root pom: Kafka 4.2.2's 1.11.2 has a HIGH CVE (Trivy). Drop when Spring Boot manages a fixed Kafka |
| snappy-java | 1.1.10.9 (phase 6) | Override in the root pom: 1.1.10.7 has two HIGH CVEs (Trivy). Same as above |
| Traefik (kind only) | `traefik:v3.8.1` (phase 6) | Ingress controller for the local cluster; ingress-nginx is retired |
| kind | v0.33.0 (phase 6) | Local Kubernetes; same version in CI (`helm/kind-action`) |
| Trivy | `aquasec/trivy:0.77.0` (phase 6) | Latest on 2026-12-09; run as a container in CI |
| GitHub Actions | pinned to commit SHAs (phase 6) | checkout v7.0.1, setup-java v6.3.0, setup-node v6.5.0 (v7 is out; a major upgrade is not part of phase 6), cache v6.1.0, docker/* (login v4.8.0, metadata v6.2.0, setup-qemu v4.4.0, setup-buildx v4.4.1, build-push v7.4.0), kind-action v1.15.2 |

When upgrading Spring Boot, check the Spring Cloud compatibility table first:
https://spring.io/projects/spring-cloud#overview
