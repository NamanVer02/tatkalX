---
title: 'Sprint 1: Foundation, Users/Auth & Slots'
type: feature
ticket: ''
created: '2026-12-06'
status: in-progress
baseline_revision: 'NO_VCS'
route: full
route_source: auto
risk: medium
review: ''
review_source: ''
lenses_ran: []
review_loop_iteration: 0
context:
  - _bmad-output/initiative-stampede-mvp/prd-stampede-mvp.md
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** The `tatkalX` repository is greenfield and needs the Sprint 1 foundation (`E1-S1` bootstrap, `E1-S2` `users` & `auth` JWT security, and `E1-S3` `slots` CRUD & browse) before holds, bookings, and payments can be built in Sprints 2–3.

**Approach:** Bootstrap a Spring Boot modular monolith (`com.tatkalx`) with Maven Wrapper, Docker Compose (PostgreSQL), Flyway `V1__init.sql` (full MVP schema), OpenAPI, Actuator, `Clock` bean, RFC 7807 `ProblemDetail` handling, `users`/`auth` JWT authentication, and `slots` endpoints verified with Testcontainers.

## Boundaries & Constraints

**Always:**
- Enforce acyclic module dependencies: `auth -> users`, `slots -> common`, `all -> common`.
- Use UTC (`Instant` / `TIMESTAMPTZ`) and an injectable `Clock` bean.
- Return RFC 7807 `ProblemDetail` for all `400`/`401`/`403`/`404`/`409` errors.
- Omit `CHECK (available_capacity >= 0)` on `slots` in `V1__init.sql` (intentional for MVP naive-concurrency demo).

**Never:**
- Do not implement Sprint 2–3 modules (`holds`, `bookings`, `payments`) or Redis/Kafka/outbox.
- Do not allow client-supplied `role` escalation on `POST /api/v1/auth/register`.

## I/O & Edge-Case Matrix

| ID | Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----|----------|--------------|---------------------------|----------------|
| US-1 | Register new user | Valid `email`, `password` | `201 Created` with `USER` role | `409 Conflict` if email exists; `400` on blank/invalid |
| US-1 | Login | Valid `email` & `password` | `200 OK` with signed JWT (`userId`, `role`) | `401 Unauthorized` on bad credentials |
| US-2 | Create slot | `OPERATOR` JWT + valid slot | `201 Created`, `availableCapacity == totalCapacity` | `403` for `USER`; `400` if `endTime <= startTime` or past `startTime` |
| US-3 | Browse slots | `GET /api/v1/slots` (public) | `200 OK` paginated upcoming slots (`availableCapacity > 0`) | Clamped `page >= 0`, `1 <= size <= 100` |
| US-3 | Get slot by ID | `GET /api/v1/slots/{id}` | `200 OK` with slot details | `404 Not Found` if missing |

</frozen-after-approval>

## Code Map

- `_bmad-output/initiative-stampede-mvp/prd-stampede-mvp.md` -- Governing MVP PRD (Sprint 1 = `E1-S1`, `E1-S2`, `E1-S3`).
- `pom.xml`, `mvnw` -- Maven build & wrapper (Spring Boot 3.x, Web, Security, Data JPA, Validation, Flyway, PostgreSQL, Actuator, SpringDoc OpenAPI, JJWT, Testcontainers).
- `docker-compose.yml` -- Local PostgreSQL 16 service.
- `src/main/resources/application.yml` -- Env-driven config (`JWT_SECRET`, `JWT_EXPIRATION_MS`, `HOLD_TTL_SECONDS`, `EXPIRY_POLL_INTERVAL_MS`).
- `src/main/resources/db/migration/V1__init.sql` -- Full MVP schema (`users`, `slots`, `holds`, `bookings`, `payments`) + indexes.
- `src/main/java/com/tatkalx/common/` -- `GlobalExceptionHandler` (`ProblemDetail`), `ClockConfig`, `OpenApiConfig`.
- `src/main/java/com/tatkalx/users/` -- `User`, `Role` (`USER`, `OPERATOR`), `UserRepository`.
- `src/main/java/com/tatkalx/auth/` -- `JwtService`, `JwtAuthenticationFilter`, `SecurityConfig`, `AuthController`, `DevOperatorSeeder`.
- `src/main/java/com/tatkalx/slots/` -- `Slot`, `SlotRepository`, `SlotService`, `SlotController`.

## Tasks & Acceptance

**Execution:**
- [ ] `pom.xml`, `docker-compose.yml`, `src/main/resources/application.yml`, `src/main/resources/db/migration/V1__init.sql` -- Bootstrap project, Compose, env config, and Flyway schema -- E1-S1 foundation.
- [ ] `src/main/java/com/tatkalx/TatkalXApplication.java`, `src/main/java/com/tatkalx/common/*` -- Main app, `Clock` bean, `ProblemDetail` handler, OpenAPI config -- E1-S1 cross-cutting.
- [ ] `src/main/java/com/tatkalx/users/*`, `src/main/java/com/tatkalx/auth/*` -- User entity/repo, JWT auth, `SecurityConfig` (`permitAll` for `/api/v1/auth/**`, `/swagger-ui/**`, `/v3/api-docs/**`, `/actuator/health`, `GET /api/v1/slots/**`), `dev` operator seeder -- E1-S2.
- [ ] `src/main/java/com/tatkalx/slots/*` -- Slot entity, repo, service, controller (`POST /api/v1/slots`, `GET /api/v1/slots`, `GET /api/v1/slots/{id}`) -- E1-S3.
- [ ] `src/test/java/com/tatkalx/Sprint1IntegrationTest.java` -- Testcontainers integration tests covering `US-1`, `US-2`, `US-3`, and edge cases in I/O matrix -- E1-S3 verification.

**Acceptance Criteria:**
- US-1/US-2/US-3: WHEN `./mvnw test` runs against Testcontainers PostgreSQL, all Sprint 1 auth, role, slot creation, and slot browse scenarios pass.
- US-9: WHEN `/actuator/health` is requested without a JWT, the system returns `200 OK`.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Verification

**Commands:**
- `./mvnw test` -- expected: all Sprint 1 Testcontainers integration tests pass with exit code 0.
