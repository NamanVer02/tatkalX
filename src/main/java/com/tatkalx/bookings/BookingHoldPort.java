package com.tatkalx.bookings;

import java.time.Instant;
import java.util.UUID;

public interface BookingHoldPort {
    boolean isHoldExpired(UUID holdId, Instant now);
    void markHoldExpired(UUID holdId);
    void markHoldReleased(UUID holdId);
    void releaseCapacity(UUID slotId, int seatCount);
}
