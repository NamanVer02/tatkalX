package com.tatkalx.bookings;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    Optional<Booking> findByHoldId(UUID holdId);

    @Query(
            value = """
                    SELECT b.id AS bookingId,
                           b.slot_id AS slotId,
                           b.seat_count AS seatCount,
                           b.total_amount_cents AS totalAmountCents,
                           b.status AS status,
                           b.created_at AS createdAt,
                           h.expires_at AS holdExpiresAt
                    FROM bookings b
                    JOIN holds h ON b.hold_id = h.id
                    WHERE b.user_id = :userId
                    ORDER BY b.created_at DESC
                    """,
            countQuery = "SELECT COUNT(*) FROM bookings WHERE user_id = :userId",
            nativeQuery = true
    )
    Page<BookingHistoryProjection> findHistoryByUserId(@Param("userId") UUID userId, Pageable pageable);

    interface BookingHistoryProjection {
        UUID getBookingId();
        UUID getSlotId();
        int getSeatCount();
        long getTotalAmountCents();
        String getStatus();
        Instant getCreatedAt();
        Instant getHoldExpiresAt();
    }
}
