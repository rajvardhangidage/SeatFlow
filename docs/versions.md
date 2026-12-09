# Versions

Checked against start.spring.io on 2026-12-04.

| What | Version | Why |
|---|---|---|
| Java | 21 | LTS, the version in PLAN.md |
| Spring Boot | 4.1.3 | Latest 4.1.x. 4.2.0 is out, but 4.1.x pairs with Spring Cloud 2025.1.x |
| Spring Cloud | 2025.1.5 (from phase 1) | Supports Boot >= 4.0.0 and < 4.2.0-M1 |
| Maven | 3.10.2 (wrapper) | What start.spring.io generates |
| MySQL | 8.4 | 8.x LTS; same image in Compose and Testcontainers |

When upgrading Spring Boot, check the Spring Cloud compatibility table first:
https://spring.io/projects/spring-cloud#overview
