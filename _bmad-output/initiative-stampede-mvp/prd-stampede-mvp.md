# tatkalX — MVP Product Requirements Document (PRD)

**Initiative:** `initiative-stampede-mvp`  
**Status:** Draft (v1.1 — Review-Hardened)  
**Target Timeline:** ~1 week part-time (~18 hours across 3 mini-sprints, solo developer)  
**Tech Stack:** Java 21, Spring Boot, PostgreSQL, Flyway, Docker Compose, OpenAPI, Testcontainers

---

## 1. Overview & Goals

tatkalX is a flash-booking engine for limited-capacity time slots (such as ferry rides, trek permits, or event slots) designed to survive Tatkal-style (sudden, bursty) traffic spikes.

The **MVP** is intentionally simple, readable, and correct under light load. It establishes clean module boundaries and extension seams so later phases can run load tests, intentionally expose naive-concurrency failures (such as overselling), and harden the system without rewriting core domain logic.

### Out of Scope (MVP — Extension Points Only)
- Redis-based holds/locks, Kafka/event pipeline, outbox pattern, caching layers
- Waitlists, dynamic pricing, lotteries, multi-operator support
- Real payment gateway, notifications, frontend polish
- Kubernetes, service mesh, microservices

---

## 2. User Stories & Acceptance Criteria

All errors use RFC 7807 `ProblemDetail` (`400 Bad Request` for validation, `401 Unauthorized` for missing/invalid JWT, `403 Forbidden` for role/ownership mismatch, `404 Not Found` for missing resources, `409 Conflict` for state/capacity/uniqueness conflicts, `410 Gone` for expired holds). All timestamps use UTC (`Instant` / `TIMESTAMPTZ`).

### US-1: User Registration & Login (JWT Auth)
**Actor — Goal:** User or operator registers and logs in to obtain a signed JWT.
- `POST /api/v1/auth/register` creates a user with `USER` role (ignores any client-supplied role) and returns `201 Created`; returns `409 Conflict` on duplicate email and `400 Bad Request` on invalid input.
- `POST /api/v1/auth/login` validates credentials and returns `200 OK` with a signed JWT (`userId`, `role`, configurable `jwt.expirationMs`); returns `401 Unauthorized` on bad credentials.
- A seeded `OPERATOR` account is available under the `dev`/`local` profile (configured via environment variables).
- `SecurityFilterChain` permits `/api/v1/auth/**`, `/swagger-ui/**`, `/v3/api-docs/**`, `/actuator/health`, and `GET /api/v1/slots/**`; all other endpoints require a valid JWT.

### US-2: Operator Slot Creation
**Actor — Goal:** Operator creates bookable time slots with capacity and price.
- `POST /api/v1/slots` (requires `OPERATOR` role; `403 Forbidden` otherwise) accepts `title` (`@NotBlank`), `startTime` (`@Future`), `endTime` (`> startTime`), `totalCapacity` (`> 0`), and `priceCents` (`>= 0`).
- Initializes `availableCapacity = totalCapacity` and returns `201 Created` with the created slot.

### US-3: Browse Available Slots
**Actor — Goal:** User browses upcoming slots and remaining capacity.
- `GET /api/v1/slots` returns a paginated list (`page >= 0`, `1 <= size <= 100`, default `20`) of upcoming bookable slots (`startTime > now` and `availableCapacity > 0`), sorted by `startTime ASC`.
- `GET /api/v1/slots/{id}` returns slot details (`404 Not Found` if missing).

### US-4: Place Temporary Hold on Seats
**Actor — Goal:** User places a temporary hold on `seatCount` seats while completing payment.
- `POST /api/v1/holds` (requires `USER` or `OPERATOR` role) accepts `slotId` and `seatCount` (`1 <= seatCount <= maxSeatsPerHold`).
- Returns `404 Not Found` if `slotId` is missing, `409 Conflict` if `slot.startTime <= now` or `slot.availableCapacity < seatCount`.
- Reserves `seatCount` via `CapacityReservationPort`, creates a `Hold` (`status: ACTIVE`, `expiresAt = now + configurableTTL`, default: 5 minutes), and creates a `Booking` (`status: HELD`, `totalAmountCents = slot.priceCents * seatCount`).
- Returns `201 Created` with `holdId`, `bookingId`, `expiresAt`, and `status: HELD`.

### US-5: Mocked Payment Processing
**Actor — Goal:** User pays for a held booking via a mocked payment step.
- `POST /api/v1/payments` (requires `USER` or `OPERATOR` role) accepts `bookingId` and optional `mockOutcome` (`SUCCESS`, `FAILURE`, `TIMEOUT`; defaults to `SUCCESS`, or `X-Mock-Payment-Outcome` header).
- Returns `404 Not Found` if `bookingId` is missing, `403 Forbidden` if `booking.userId` does not match the authenticated user, `409 Conflict` if `booking.status != HELD`.
- If `hold.expiresAt <= now`, lazily transitions `Hold` to `EXPIRED`, `Booking` to `EXPIRED`, releases `seatCount` via `CapacityReservationPort`, and returns `410 Gone`.
- `SUCCESS`: records `Payment(SUCCESS)`, transitions `Hold` (`ACTIVE -> CONSUMED`) and `Booking` (`HELD -> PAID -> CONFIRMED` atomically in one transaction), returns `200 OK` with `PaymentResponse`.
- `FAILURE`: records `Payment(FAILURE)`, transitions `Hold` (`ACTIVE -> RELEASED`) and `Booking` (`HELD -> EXPIRED`), releases `seatCount` via `CapacityReservationPort`, returns `200 OK` with `PaymentResponse`.
- `TIMEOUT`: records `Payment(TIMEOUT)`, leaves `Hold` (`ACTIVE`) and `Booking` (`HELD`) so the user can retry while `!expired` or the expiry job releases seats, returns `200 OK` with `PaymentResponse`.

### US-6: Hold Expiry & Seat Release
**Actor — Goal:** System automatically releases expired holds so abandoned seats return to inventory.
- A scheduled background job (configurable `EXPIRY_POLL_INTERVAL_MS`, default 30 seconds) queries `ACTIVE` holds where `expiresAt <= now` and `booking.status == HELD`.
- Processes each hold in an isolated transaction (`REQUIRES_NEW`) so one failure does not roll back the batch: marks `Hold` as `EXPIRED`, transitions `Booking` (`HELD -> EXPIRED`), and releases `seatCount` via `CapacityReservationPort`.

### US-7: Booking Cancellation & Seat Release
**Actor — Goal:** User cancels a `HELD` or `CONFIRMED` booking and releases its seats.
- `POST /api/v1/bookings/{id}/cancel` verifies ownership (`booking.userId` matches the authenticated user; `403 Forbidden` on mismatch, `404 Not Found` if missing).
- If `booking.status == HELD` and `hold.expiresAt <= now`, lazily expires the hold/booking and returns `410 Gone`.
- Disallows cancellation if `booking.status` is `EXPIRED` or `CANCELLED`, or if `slot.startTime <= now` (`409 Conflict`).
- Transitions `Booking` to `CANCELLED`, marks `Hold` as `RELEASED` (if `HELD`), and releases `seatCount` via `CapacityReservationPort`.

### US-8: User Booking History
**Actor — Goal:** User views their booking history.
- `GET /api/v1/bookings` returns a paginated list (`page >= 0`, `1 <= size <= 100`, default `20`) for the authenticated user, ordered by `createdAt DESC`, including `bookingId`, `slotId`, `seatCount`, `totalAmountCents`, `status`, `createdAt`, and `holdExpiresAt` (joined from `holds`).

### US-9: Observability Hooks
**Actor — Goal:** Developer observes throughput, latency, and lifecycle events for load testing.
- Exposes `/actuator/health` (public) and `/actuator/metrics` / `/actuator/prometheus` (authenticated or internal).
- Emits structured logs with MDC keys (`requestId`, `userId`, `bookingId`, `slotId`) and Micrometer counters (`tatkalx.holds.created`, `tatkalx.holds.rejected`, `tatkalx.holds.expired`, `tatkalx.bookings.confirmed`, `tatkalx.bookings.cancelled`).

---

## 3. Known Limitations & Risks (Naive MVP Backlog)

These limitations are **intentional** in the MVP so later load-testing phases can expose and fix them:

| # | Limitation / Risk | Trigger | Planned Phase-2 Seam / Fix |
| --- | --- | --- | --- |
| 1 | **Lost Updates & Overselling** | Concurrent `POST /api/v1/holds` in plain `@Transactional` without `SELECT FOR UPDATE` or `@Version` | Swap `DatabaseNaiveCapacityReservation` for `PessimisticLockReservation`, `OptimisticLockReservation`, or `RedisHoldReservation` via `CapacityReservationPort` |
| 2 | **Double-Release Race** | User cancels/pays at the exact moment the expiry job sweeps the same hold | Atomic conditional state update (`WHERE status = 'HELD'`) + pessimistic/Redis lock |
| 3 | **30s Stale-Hold Window** | Unclaimed expired holds sit until the next `@Scheduled` sweep (mitigated on direct `/payments` or `/cancel` via lazy check) | Redis TTL keyspace notifications / shorter sweep with ShedLock |
| 4 | **No Idempotency Keys** | Retrying `POST /api/v1/holds` or `POST /api/v1/payments` creates duplicate holds or double-charges | `Idempotency-Key` header + unique key store |
| 5 | **Single-Instance Scheduler** | Multiple app instances run `@Scheduled` expiry sweeps concurrently | Distributed lock (ShedLock) |
| 6 | **No Rate Limiting or Fair Queueing** | Flash spikes hit PostgreSQL directly without backpressure | Token-bucket rate limiter / virtual waiting room |
| 7 | **Non-Atomic Cross-Entity Updates** | Crash mid-flight without outbox leaves downstream consumers out of sync | `OutboxEventPublisher` + Kafka via `BookingEventPublisher` |

---

## 4. High-Level Architecture & Extension Seams

**Style:** Modular monolith (Spring Boot, package-by-feature) with strict acyclic dependencies:
`payments -> bookings, holds` | `holds -> slots, bookings` | `bookings -> slots` | `auth -> users` | `all -> common` (no cycles).

```
com.tatkalx
├── users       (User entity, UserRepository, role definitions)
├── auth        (JWT issuance/validation, SecurityConfig, auth endpoints)
├── slots       (Slot entity, Slot CRUD, capacity queries)
├── holds       (Hold entity, CapacityReservationPort, TTL config, expiry scheduler)
├── bookings    (Booking entity, BookingStateMachine, history, cancellation)
├── payments    (PaymentGateway, MockPaymentGateway, payment records)
└── common      (ProblemDetail handler, Clock bean, Actuator/MDC logging, OpenAPI)
```

### Extension Seams
1. **`CapacityReservationPort`** (`holds`): Exposes `reserve(UUID slotId, int seatCount)` and `release(UUID slotId, int seatCount)`. All capacity mutations go through this port. The MVP uses `DatabaseNaiveCapacityReservation` (plain `@Transactional` read-check-write).
2. **`PaymentGateway`** (`payments`): Exposes `charge(UUID bookingId, long amountCents)`. The MVP uses `MockPaymentGateway` (reading optional `mockOutcome` / `X-Mock-Payment-Outcome`).
3. **`BookingEventPublisher`** (`bookings`): The MVP uses `LoggingEventPublisher`. Later phases swap in `OutboxEventPublisher` or `KafkaEventPublisher`.

---

## 5. Data Model Draft & Booking State Machine

### Entities (PostgreSQL + Flyway `V1__init.sql`)
- **`users`**: `id (UUID PK)`, `email (UNIQUE)`, `password_hash`, `role (USER | OPERATOR)`, `created_at (TIMESTAMPTZ)`
- **`slots`**: `id (UUID PK)`, `title`, `start_time (TIMESTAMPTZ)`, `end_time (TIMESTAMPTZ)`, `total_capacity (INT)`, `available_capacity (INT)`, `price_cents (BIGINT)`, `created_at (TIMESTAMPTZ)`. Constraint: `CHECK (available_capacity <= total_capacity)`. *(Note: `CHECK (available_capacity >= 0)` is intentionally omitted in MVP so concurrent overselling manifests visibly rather than failing with unhandled SQL `500`s.)*
- **`holds`**: `id (UUID PK)`, `slot_id (FK -> slots)`, `user_id (FK -> users)`, `seat_count (INT)`, `status (ACTIVE | CONSUMED | EXPIRED | RELEASED)`, `expires_at (TIMESTAMPTZ)`, `created_at (TIMESTAMPTZ)`. Index: `(status, expires_at)`.
- **`bookings`**: `id (UUID PK)`, `user_id (FK -> users)`, `slot_id (FK -> slots)`, `hold_id (UUID UNIQUE FK -> holds)`, `seat_count (INT)`, `total_amount_cents (BIGINT)`, `status (HELD | PAID | CONFIRMED | EXPIRED | CANCELLED)`, `created_at (TIMESTAMPTZ)`, `updated_at (TIMESTAMPTZ)`. Index: `(user_id, created_at DESC)`.
- **`payments`**: `id (UUID PK)`, `booking_id (FK -> bookings, 1:N)`, `amount_cents (BIGINT)`, `status (SUCCESS | FAILURE | TIMEOUT)`, `created_at (TIMESTAMPTZ)`.

### Booking State Machine
```
[Create Hold] ──► HELD ──(Payment SUCCESS)──► PAID ──► CONFIRMED
                   │                                       │
                   ├──(TTL Elapsed / Payment FAILURE)──► EXPIRED
                   │                                       │
                   └──(User Cancel)────────────────────► CANCELLED ◄──(User Cancel)
```
- A dedicated `BookingStateMachine` component enforces valid transitions (`InvalidStateTransitionException` -> `409 Conflict`). `HELD -> PAID -> CONFIRMED` executes atomically in one `@Transactional` boundary with two logged state transitions.

---

## 6. Prioritized Sprint Breakdown (~18h Part-Time, 3 Mini-Sprints)

| Sprint | ID | Story | Maps To | Priority | Est. |
| --- | --- | --- | --- | --- | --- |
| **Sprint 1** | `E1-S1` | Project bootstrap: Spring Boot, Java 21, `docker-compose.yml` (PostgreSQL + app), Flyway `V1__init.sql`, `application.yml` env vars (`JWT_SECRET`, `JWT_EXPIRATION_MS`, `HOLD_TTL_SECONDS`, `EXPIRY_POLL_INTERVAL_MS`), OpenAPI, `Clock` bean, `ProblemDetail` | Foundation, US-9 | P0 | 2.5h |
| **Sprint 1** | `E1-S2` | `users` & `auth` modules: registration (`409` duplicate), login, JWT filter, `SecurityFilterChain` `permitAll` rules, `dev` seeded `OPERATOR` | US-1 | P0 | 2.5h |
| **Sprint 1** | `E1-S3` | `slots` module: create slot (`OPERATOR`), paginated upcoming browse (`GET /api/v1/slots`), get by ID, Testcontainers test | US-2, US-3 | P0 | 2h |
| **Sprint 2** | `E2-S1` | `bookings` module: `Booking` entity, `BookingStateMachine`, `BookingEventPublisher` seam | US-4, US-5, US-7 | P0 | 2h |
| **Sprint 2** | `E2-S2` | `holds` module: `CapacityReservationPort` + `DatabaseNaiveCapacityReservation`, `POST /api/v1/holds` with TTL, `GET /api/v1/bookings` history | US-4, US-8 | P0 | 2.5h |
| **Sprint 2** | `E2-S3` | Hold expiry: `@Scheduled` job (`REQUIRES_NEW` per hold) releasing `HELD` bookings and restoring capacity | US-6 | P0 | 1.5h |
| **Sprint 3** | `E3-S1` | `payments` module: `PaymentGateway` seam + `MockPaymentGateway` (`SUCCESS`/`FAILURE`/`TIMEOUT`), `POST /api/v1/payments` with lazy expiry & retries | US-5 | P0 | 2h |
| **Sprint 3** | `E3-S2` | Booking cancellation: `POST /api/v1/bookings/{id}/cancel` with ownership, `startTime > now`, and lazy expiry checks | US-7 | P0 | 1.5h |
| **Sprint 3** | `E3-S3` | Observability & E2E verification: Micrometer counters, MDC logging, Testcontainers E2E suite (happy path, expiry, failure, timeout+retry, cancel) + multi-threaded naive overselling demo test | US-9 | P1 | 2h |
