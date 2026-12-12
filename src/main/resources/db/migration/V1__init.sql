CREATE TABLE users (
    id UUID PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(32) NOT NULL CHECK (role IN ('USER', 'OPERATOR')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Note: CHECK (available_capacity >= 0) is intentionally omitted in MVP
-- so concurrent overselling manifests visibly rather than failing with SQL 500s.
CREATE TABLE slots (
    id UUID PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    start_time TIMESTAMPTZ NOT NULL,
    end_time TIMESTAMPTZ NOT NULL,
    total_capacity INT NOT NULL CHECK (total_capacity > 0),
    available_capacity INT NOT NULL,
    price_cents BIGINT NOT NULL CHECK (price_cents >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_slots_time_range CHECK (end_time > start_time),
    CONSTRAINT chk_slots_capacity_upper CHECK (available_capacity <= total_capacity)
);

CREATE INDEX idx_slots_upcoming ON slots (start_time ASC) WHERE available_capacity > 0;

CREATE TABLE holds (
    id UUID PRIMARY KEY,
    slot_id UUID NOT NULL REFERENCES slots(id),
    user_id UUID NOT NULL REFERENCES users(id),
    seat_count INT NOT NULL CHECK (seat_count > 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('ACTIVE', 'CONSUMED', 'EXPIRED', 'RELEASED')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_holds_status_expires_at ON holds (status, expires_at);

CREATE TABLE bookings (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    slot_id UUID NOT NULL REFERENCES slots(id),
    hold_id UUID NOT NULL UNIQUE REFERENCES holds(id),
    seat_count INT NOT NULL CHECK (seat_count > 0),
    total_amount_cents BIGINT NOT NULL CHECK (total_amount_cents >= 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('HELD', 'PAID', 'CONFIRMED', 'EXPIRED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_bookings_user_created ON bookings (user_id, created_at DESC);

CREATE TABLE payments (
    id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES bookings(id),
    amount_cents BIGINT NOT NULL CHECK (amount_cents >= 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('SUCCESS', 'FAILURE', 'TIMEOUT')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_payments_booking_id ON payments (booking_id);
