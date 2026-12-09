# Versions

Checked against start.spring.io on 2026-12-04.

| What | Version | Why |
|---|---|---|
| Java | 21 | LTS, the version in PLAN.md |
| Spring Boot | 4.1.3 | Latest 4.1.x. 4.2.0 is out, but 4.1.x pairs with Spring Cloud 2025.1.x |
| Spring Cloud | 2025.1.5 (from phase 1) | Supports Boot >= 4.0.0 and < 4.2.0-M1 |
| Maven | 3.10.2 (wrapper) | What start.spring.io generates |
| MySQL | 8.4 | 8.x LTS; same image in Compose and Testcontainers |
| Resilience4j | 2.3.0 (from phase 4) | Managed by the Spring Cloud 2025.1.5 BOM; only `resilience4j-circuitbreaker` is used |
| Bucket4j | 8.14.0 (from phase 4) | Not managed by Boot or Spring Cloud; pinned as `bucket4j.version` in the root pom. Latest on Maven Central on 2026-12-09 |
| Lettuce | 7.5.2 (from phase 4) | Managed by Spring Boot; the gateway uses it directly for the rate-limit buckets |
| Redis | 7.4 (from phase 4) | Same image in Compose and Testcontainers |
| Micrometer Tracing | 1.7.3 (from phase 5) | Managed by Spring Boot; Brave bridge |
| Brave | 6.3.1 (from phase 5) | Managed by Spring Boot |
| Zipkin reporter | 3.5.3 (from phase 5) | Managed by Spring Boot (`spring-boot-starter-zipkin`) |
| Micrometer / Prometheus registry | 1.17.3 (from phase 5) | Managed by Spring Boot |
| Resilience4j Micrometer | 2.3.0 (from phase 5) | Spring Cloud BOM; circuit breaker metrics |
| Zipkin server image | `openzipkin/zipkin:3.6.1` (from phase 5) | Latest on 2026-12-09 |
| Prometheus image | `prom/prometheus:v3.16.0` (from phase 5) | Latest on 2026-12-09 |
| Grafana image | `grafana/grafana:13.4.0` (from phase 5) | Latest on 2026-12-09 |

When upgrading Spring Boot, check the Spring Cloud compatibility table first:
https://spring.io/projects/spring-cloud#overview
