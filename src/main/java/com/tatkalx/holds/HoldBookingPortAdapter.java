package com.tatkalx.holds;

import com.tatkalx.bookings.BookingHoldPort;
import com.tatkalx.common.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class HoldBookingPortAdapter implements BookingHoldPort {

    private final HoldRepository holdRepository;
    private final CapacityReservationPort capacityReservationPort;

    public HoldBookingPortAdapter(
            HoldRepository holdRepository,
            CapacityReservationPort capacityReservationPort
    ) {
        this.holdRepository = holdRepository;
        this.capacityReservationPort = capacityReservationPort;
    }

    @Override
    public boolean isHoldExpired(UUID holdId, Instant now) {
        Hold hold = holdRepository.findById(holdId)
                .orElseThrow(() -> new ResourceNotFoundException("Hold not found: " + holdId));
        return !hold.getExpiresAt().isAfter(now);
    }

    @Override
    public void markHoldExpired(UUID holdId) {
        Hold hold = holdRepository.findById(holdId)
                .orElseThrow(() -> new ResourceNotFoundException("Hold not found: " + holdId));
        hold.setStatus(HoldStatus.EXPIRED);
    }

    @Override
    public void markHoldReleased(UUID holdId) {
        Hold hold = holdRepository.findById(holdId)
                .orElseThrow(() -> new ResourceNotFoundException("Hold not found: " + holdId));
        hold.setStatus(HoldStatus.RELEASED);
    }

    @Override
    public void releaseCapacity(UUID slotId, int seatCount) {
        capacityReservationPort.release(slotId, seatCount);
    }
}
