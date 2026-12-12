---
title: 'Sprint 3: Mock Payments, Cancellation & Observability'
type: feature
ticket: ''
created: '2026-12-12'
status: in-progress
baseline_revision: ''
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

**Problem:** `tatkalX` has `users`, `auth`, `slots`, `bookings`, and `holds` from Sprints 1–2, but users cannot yet complete mocked payments (`SUCCESS`, `FAILURE`, `TIMEOUT`), cancel `HELD`/`CONFIRMED` bookings, or observe domain metrics and MDC correlation logs.

**Approach:** Implement Sprint 3 (`E3-S1` `payments` module with `PaymentGateway` seam + `MockPaymentGateway` + `POST /api/v1/payments`, `E3-S2` `POST /api/v1/bookings/{id}/cancel` with ownership/cutoff/lazy-expiry checks, and `E3-S3` Micrometer counters + MDC logging + E2E Testcontainers suite including a multi-threaded naive overselling demo test).

## Boundaries & Constraints

**Always:**
- Enforce acyclic module dependencies: `payments -> bookings, holds`; `holds -> slots, bookings`; `bookings -> slots`; `all -> common`.
- Route all capacity mutations through `CapacityReservationPort.release(...)`.
- Use injected `Clock` (UTC) for all `expiresAt` and `startTime` checks.
- Return RFC 7807 `ProblemDetail` for `400`/`401`/`403`/`404`/`409`/`410` (add `GoneException` -> `410 Gone` for lazy-expired holds).

**Never:**
- Do not add Redis, Kafka, outbox, or pessimistic/optimistic locking (keep the naive MVP baseline intact).

## I/O & Edge-Case Matrix

| ID | Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----|----------|--------------|---------------------------|----------------|
| US-5 | Payment `SUCCESS` | `POST /api/v1/payments` (`HELD`, `!expired`, owner) | `200 OK`; `Payment(SUCCESS)`; `Hold -> CONSUMED`; `Booking: HELD -> PAID -> CONFIRMED` | `404` missing booking; `403` non-owner; `409` if not `HELD`; `410` if expired (lazy release) |
| US-5 | Payment `FAILURE` | `POST /api/v1/payments` (`mockOutcome=FAILURE`) | `200 OK`; `Payment(FAILURE)`; `Hold -> RELEASED`; `Booking -> EXPIRED`; seats released | Same guards as above |
| US-5 | Payment `TIMEOUT` & retry | `mockOutcome=TIMEOUT`, then `SUCCESS` | `200 OK`; `Payment(TIMEOUT)`; `Hold` stays `ACTIVE`, `Booking` stays `HELD`; retry succeeds | `1:N` `payments -> bookings` |
| US-7 | Cancel booking | `POST /api/v1/bookings/{id}/cancel` (`HELD` or `CONFIRMED`, `slot.startTime > now`, owner) | `200 OK`; `Booking -> CANCELLED`; `Hold -> RELEASED` (if `HELD`); seats released | `404` missing; `403` non-owner; `409` if `EXPIRED`/`CANCELLED` or `slot.startTime <= now`; `410` if `HELD` & expired |
| US-9 | Observability & Naive Concurrency | Micrometer counters + MDC + concurrent `POST /api/v1/holds` | `/actuator/metrics` exposes `tatkalx.*` counters; multi-threaded test demonstrates overselling | — |

</frozen-after-approval>

## Code Map

- `_bmad-output/initiative-stampede-mvp/prd-stampede-mvp.md` -- Governing MVP PRD (Sprint 3 = `E3-S1`, `E3-S2`, `E3-S3`).
- `src/main/java/com/tatkalx/common/GlobalExceptionHandler.java` -- Add `GoneException` (`410 Gone`).
- `src/main/java/com/tatkalx/common/` -- `RequestMdcFilter` (`requestId`, `userId` MDC).
- `src/main/java/com/tatkalx/payments/` -- `Payment`, `PaymentStatus`, `PaymentRepository`, `PaymentGateway`, `MockPaymentGateway`, `PaymentService`, `PaymentController`.
- `src/main/java/com/tatkalx/bookings/BookingController.java` & `BookingCancellationService.java` -- `POST /api/v1/bookings/{id}/cancel`.
- `src/main/java/com/tatkalx/holds/` -- Micrometer counters (`tatkalx.holds.created`, `rejected`, `expired`).
- `src/test/java/com/tatkalx/Sprint3IntegrationTest.java` -- E2E tests + multi-threaded naive overselling demo test.

## Tasks & Acceptance

**Execution:**
- [ ] `src/main/java/com/tatkalx/common/GoneException.java`, `GlobalExceptionHandler.java`, `RequestMdcFilter.java` -- Add `410 Gone` `ProblemDetail` mapping and MDC request/user logging filter -- E3-S1 & E3-S3.
- [ ] `src/main/java/com/tatkalx/payments/*` -- `Payment` entity, `PaymentStatus`, `PaymentRepository`, `PaymentGateway` seam, `MockPaymentGateway`, `PaymentService` (with lazy expiry + `TIMEOUT` retry), `PaymentController` (`POST /api/v1/payments`) -- E3-S1.
- [ ] `src/main/java/com/tatkalx/bookings/BookingCancellationService.java`, `BookingController.java` -- `POST /api/v1/bookings/{id}/cancel` with ownership, `slot.startTime > now`, lazy expiry, and `CapacityReservationPort.release(...)` -- E3-S2.
- [ ] `src/main/java/com/tatkalx/holds/*`, `src/main/java/com/tatkalx/bookings/*` -- Wire Micrometer counters (`tatkalx.holds.created`, `tatkalx.holds.rejected`, `tatkalx.holds.expired`, `tatkalx.bookings.confirmed`, `tatkalx.bookings.cancelled`) -- E3-S3.
- [ ] `src/test/java/com/tatkalx/Sprint3IntegrationTest.java` -- Testcontainers E2E tests (happy path, `FAILURE`, `TIMEOUT`+retry, lazy expiry `410`, cancel `HELD`/`CONFIRMED`, `/actuator/metrics`) + multi-threaded naive overselling demo test -- E3-S3 verification.

**Acceptance Criteria:**
- US-5/US-7/US-9: WHEN `./mvnw test` runs against Testcontainers PostgreSQL, all Sprint 1, Sprint 2, and Sprint 3 integration tests pass.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Verification

**Commands:**
- `./mvnw test` -- expected: all Sprint 1, Sprint 2, and Sprint 3 Testcontainers integration tests pass with exit code 0.
