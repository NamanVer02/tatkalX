package com.tatkalx.holds;

import com.tatkalx.bookings.Booking;
import com.tatkalx.bookings.BookingRepository;
import com.tatkalx.bookings.BookingStateMachine;
import com.tatkalx.bookings.BookingStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Component
public class HoldExpiryProcessor {

    private final HoldRepository holdRepository;
    private final BookingRepository bookingRepository;
    private final BookingStateMachine bookingStateMachine;
    private final CapacityReservationPort capacityReservationPort;
    private final Clock clock;
    private final Counter holdsExpiredCounter;

    public HoldExpiryProcessor(
            HoldRepository holdRepository,
            BookingRepository bookingRepository,
            BookingStateMachine bookingStateMachine,
            CapacityReservationPort capacityReservationPort,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.holdRepository = holdRepository;
        this.bookingRepository = bookingRepository;
        this.bookingStateMachine = bookingStateMachine;
        this.capacityReservationPort = capacityReservationPort;
        this.clock = clock;
        this.holdsExpiredCounter = meterRegistry.counter("tatkalx.holds.expired");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expireHold(UUID holdId) {
        Hold hold = holdRepository.findById(holdId).orElse(null);
        if (hold == null
                || hold.getStatus() != HoldStatus.ACTIVE
                || hold.getExpiresAt().isAfter(clock.instant())) {
            return;
        }

        Booking booking = bookingRepository.findByHoldId(holdId).orElse(null);
        if (booking == null || booking.getStatus() != BookingStatus.HELD) {
            return;
        }

        hold.setStatus(HoldStatus.EXPIRED);
        holdRepository.save(hold);

        bookingStateMachine.transition(booking, BookingStatus.EXPIRED);
        bookingRepository.save(booking);

        capacityReservationPort.release(hold.getSlotId(), hold.getSeatCount());
        holdsExpiredCounter.increment();
    }
}
