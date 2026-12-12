package com.tatkalx.holds;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "holds")
public class Hold {

    @Id
    private UUID id;

    @Column(name = "slot_id", nullable = false)
    private UUID slotId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "seat_count", nullable = false)
    private int seatCount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private HoldStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Hold() {
    }

    public Hold(
            UUID id,
            UUID slotId,
            UUID userId,
            int seatCount,
            HoldStatus status,
            Instant expiresAt,
            Instant createdAt) {
        this.id = id;
        this.slotId = slotId;
        this.userId = userId;
        this.seatCount = seatCount;
        this.status = status;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSlotId() {
        return slotId;
    }

    public UUID getUserId() {
        return userId;
    }

    public int getSeatCount() {
        return seatCount;
    }

    public HoldStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setStatus(HoldStatus status) {
        this.status = status;
    }
}
