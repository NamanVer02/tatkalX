package com.tatkalx.holds;

import com.tatkalx.bookings.Booking;
import com.tatkalx.bookings.BookingService;
import com.tatkalx.bookings.BookingStatus;
import com.tatkalx.common.BadRequestException;
import com.tatkalx.common.ConflictException;
import com.tatkalx.common.ResourceNotFoundException;
import com.tatkalx.slots.Slot;
import com.tatkalx.slots.SlotRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class HoldService {

    private final HoldRepository holdRepository;
    private final SlotRepository slotRepository;
    private final CapacityReservationPort capacityReservationPort;
    private final BookingService bookingService;
    private final Clock clock;
    private final long ttlSeconds;
    private final int maxSeatsPerHold;
    private final Counter holdsCreatedCounter;
    private final Counter holdsRejectedCounter;

    public HoldService(
            HoldRepository holdRepository,
            SlotRepository slotRepository,
            CapacityReservationPort capacityReservationPort,
            BookingService bookingService,
            Clock clock,
            MeterRegistry meterRegistry,
            @Value("${tatkalx.holds.ttl-seconds:300}") long ttlSeconds,
            @Value("${tatkalx.holds.max-seats-per-hold:10}") int maxSeatsPerHold) {
        this.holdRepository = holdRepository;
        this.slotRepository = slotRepository;
        this.capacityReservationPort = capacityReservationPort;
        this.bookingService = bookingService;
        this.clock = clock;
        this.ttlSeconds = ttlSeconds;
        this.maxSeatsPerHold = maxSeatsPerHold;
        this.holdsCreatedCounter = meterRegistry.counter("tatkalx.holds.created");
        this.holdsRejectedCounter = meterRegistry.counter("tatkalx.holds.rejected");
    }

    @Transactional
    public PlaceHoldResult placeHold(UUID userId, UUID slotId, int seatCount) {
        if (seatCount < 1 || seatCount > maxSeatsPerHold) {
            throw new BadRequestException("seatCount must be between 1 and " + maxSeatsPerHold);
        }

        Slot slot = slotRepository.findById(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));

        Instant now = clock.instant();
        if (!slot.getStartTime().isAfter(now)) {
            holdsRejectedCounter.increment();
            throw new ConflictException("Cannot place hold on a slot that has already started");
        }

        try {
            capacityReservationPort.reserve(slotId, seatCount);
        } catch (ConflictException ex) {
            holdsRejectedCounter.increment();
            throw ex;
        }

        Instant expiresAt = now.plusSeconds(ttlSeconds);
        Hold hold = new Hold(
                UUID.randomUUID(),
                slotId,
                userId,
                seatCount,
                HoldStatus.ACTIVE,
                expiresAt,
                now
        );
        holdRepository.save(hold);
        holdsCreatedCounter.increment();

        long totalAmountCents = Math.multiplyExact(slot.getPriceCents(), (long) seatCount);
        Booking booking = bookingService.createHeldBooking(
                userId,
                slotId,
                hold.getId(),
                seatCount,
                totalAmountCents
        );

        return new PlaceHoldResult(hold.getId(), booking.getId(), expiresAt, booking.getStatus());
    }

    public record PlaceHoldResult(
            UUID holdId,
            UUID bookingId,
            Instant expiresAt,
            BookingStatus status
    ) {
    }
}
