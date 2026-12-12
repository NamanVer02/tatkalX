package com.tatkalx.bookings;

import com.tatkalx.common.ConflictException;
import com.tatkalx.common.GoneException;
import com.tatkalx.common.ResourceNotFoundException;
import com.tatkalx.slots.Slot;
import com.tatkalx.slots.SlotRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class BookingCancellationService {

    private final BookingRepository bookingRepository;
    private final BookingStateMachine bookingStateMachine;
    private final SlotRepository slotRepository;
    private final BookingHoldPort bookingHoldPort;
    private final Clock clock;

    public BookingCancellationService(
            BookingRepository bookingRepository,
            BookingStateMachine bookingStateMachine,
            SlotRepository slotRepository,
            BookingHoldPort bookingHoldPort,
            Clock clock
    ) {
        this.bookingRepository = bookingRepository;
        this.bookingStateMachine = bookingStateMachine;
        this.slotRepository = slotRepository;
        this.bookingHoldPort = bookingHoldPort;
        this.clock = clock;
    }

    @Transactional(noRollbackFor = GoneException.class)
    public CancelResult cancelBooking(UUID userId, UUID bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));

        if (!booking.getUserId().equals(userId)) {
            throw new AccessDeniedException("You do not own this booking");
        }

        if (booking.getStatus() == BookingStatus.EXPIRED || booking.getStatus() == BookingStatus.CANCELLED) {
            throw new ConflictException("Booking cannot be cancelled in status: " + booking.getStatus());
        }

        Slot slot = slotRepository.findById(booking.getSlotId())
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + booking.getSlotId()));

        Instant now = clock.instant();
        if (!slot.getStartTime().isAfter(now)) {
            throw new ConflictException("Cannot cancel booking after slot start time");
        }

        if (booking.getStatus() == BookingStatus.HELD
                && bookingHoldPort.isHoldExpired(booking.getHoldId(), now)) {
            bookingHoldPort.markHoldExpired(booking.getHoldId());
            bookingStateMachine.transition(booking, BookingStatus.EXPIRED);
            bookingHoldPort.releaseCapacity(booking.getSlotId(), booking.getSeatCount());
            throw new GoneException("Hold has expired for booking: " + bookingId);
        }

        if (booking.getStatus() == BookingStatus.HELD) {
            bookingHoldPort.markHoldReleased(booking.getHoldId());
        }

        bookingStateMachine.transition(booking, BookingStatus.CANCELLED);
        bookingHoldPort.releaseCapacity(booking.getSlotId(), booking.getSeatCount());

        return new CancelResult(booking.getId(), booking.getStatus(), booking.getUpdatedAt());
    }

    public record CancelResult(UUID bookingId, BookingStatus status, Instant updatedAt) {
    }
}
