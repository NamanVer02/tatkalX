---
title: 'Sprint 2: Bookings State Machine, Holds & Expiry'
type: feature
ticket: ''
created: '2026-12-12'
status: in-progress
baseline_revision: '7168d60598d4f2769066ee08194fc5b4bbdbe320'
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

**Problem:** `tatkalX` has `users`, `auth`, and `slots` from Sprint 1, but users cannot yet place temporary holds, track bookings through an explicit state machine, view booking history, or have expired holds release seats automatically.

**Approach:** Implement Sprint 2 (`E2-S1` `bookings` module + `BookingStateMachine` + `BookingEventPublisher` seam, `E2-S2` `holds` module + `CapacityReservationPort` + `DatabaseNaiveCapacityReservation` + `POST /api/v1/holds` + `GET /api/v1/bookings`, and `E2-S3` `@Scheduled` hold expiry job with `REQUIRES_NEW` per-hold isolation).

## Boundaries & Constraints

**Always:**
- Enforce acyclic module dependencies: `holds -> slots, bookings`; `bookings -> slots`; `all -> common`.
- Route all capacity mutations (`reserve` and `release`) through `CapacityReservationPort`.
- Use `DatabaseNaiveCapacityReservation` (plain `@Transactional` read-check-write, no `SELECT FOR UPDATE` or `@Version`) for the intentional naive MVP baseline.
- Use injected `Clock` (UTC) for all `expiresAt` and `startTime` checks.
- Return RFC 7807 `ProblemDetail` for `400`/`401`/`403`/`404`/`409`.

**Never:**
- Do not implement Sprint 3 (`payments` module, `POST /api/v1/payments`, `POST /api/v1/bookings/{id}/cancel`, or Micrometer/MDC).
- Do not add pessimistic/optimistic locking or Redis/Kafka.

## I/O & Edge-Case Matrix

| ID | Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----|----------|--------------|---------------------------|----------------|
| US-4 | Place hold (happy path) | Valid `slotId`, `seatCount` (`1 <= N <= maxSeatsPerHold`), `availableCapacity >= N` | `201 Created` (`holdId`, `bookingId`, `expiresAt`, `status: HELD`); `availableCapacity` decremented by `N`; `totalAmountCents = priceCents * N` | `404` if slot missing; `409` if `startTime <= now` or insufficient capacity; `400` if `seatCount < 1` or `> maxSeatsPerHold` |
| US-8 | Booking history | `GET /api/v1/bookings` (authenticated) | `200 OK` paginated list ordered `createdAt DESC` with `bookingId`, `slotId`, `seatCount`, `totalAmountCents`, `status`, `createdAt`, `holdExpiresAt` | Clamped `page >= 0`, `1 <= size <= 100` |
| US-6 | Hold expiry sweep | `ACTIVE` hold with `expiresAt <= now` and `booking.status == HELD` | `Hold.status -> EXPIRED`, `Booking.status -> EXPIRED`, `availableCapacity` incremented by `seatCount` | Isolated `REQUIRES_NEW` per hold so one failure does not roll back batch |
| US-4 | Invalid state transition | `BookingStateMachine.transition(booking, target)` with disallowed edge | Throws `InvalidStateTransitionException` | `409 Conflict` (`ProblemDetail`) |

</frozen-after-approval>

## Code Map

- `_bmad-output/initiative-stampede-mvp/prd-stampede-mvp.md` -- Governing MVP PRD (Sprint 2 = `E2-S1`, `E2-S2`, `E2-S3`).
- `src/main/resources/db/migration/V1__init.sql` -- Existing `holds` and `bookings` tables.
- `src/main/java/com/tatkalx/slots/SlotRepository.java` -- Reuse for slot lookup & capacity updates.
- `src/main/java/com/tatkalx/common/GlobalExceptionHandler.java` -- Existing `ProblemDetail` handler.
- `src/main/java/com/tatkalx/bookings/` -- `Booking`, `BookingStatus`, `BookingRepository`, `BookingStateMachine`, `BookingEventPublisher`, `LoggingEventPublisher`, `BookingService`, `BookingController`.
- `src/main/java/com/tatkalx/holds/` -- `Hold`, `HoldStatus`, `HoldRepository`, `CapacityReservationPort`, `DatabaseNaiveCapacityReservation`, `HoldService`, `HoldController`, `HoldExpiryScheduler`.

## Tasks & Acceptance

**Execution:**
- [ ] `src/main/java/com/tatkalx/bookings/*` -- `Booking` entity, `BookingStatus`, `BookingRepository`, `BookingStateMachine`, `BookingEventPublisher` + `LoggingEventPublisher`, `BookingService`, `BookingController` (`GET /api/v1/bookings`) -- E2-S1 & US-8.
- [ ] `src/main/java/com/tatkalx/holds/*` -- `Hold` entity, `HoldStatus`, `HoldRepository`, `CapacityReservationPort` + `DatabaseNaiveCapacityReservation`, `HoldService`, `HoldController` (`POST /api/v1/holds`) -- E2-S2.
- [ ] `src/main/java/com/tatkalx/holds/HoldExpiryScheduler.java`, `src/main/java/com/tatkalx/TatkalXApplication.java` -- Enable scheduling (`@EnableScheduling`) and implement `@Scheduled` expiry sweep with `REQUIRES_NEW` per hold -- E2-S3.
- [ ] `src/test/java/com/tatkalx/Sprint2IntegrationTest.java` -- Testcontainers integration tests covering `POST /api/v1/holds`, `GET /api/v1/bookings`, `BookingStateMachine`, and hold expiry seat release -- Sprint 2 verification.

**Acceptance Criteria:**
- US-4/US-6/US-8: WHEN `./mvnw test` runs against Testcontainers PostgreSQL, all Sprint 1 and Sprint 2 integration tests pass.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Verification

**Commands:**
- `./mvnw test` -- expected: all Sprint 1 and Sprint 2 Testcontainers integration tests pass with exit code 0.
