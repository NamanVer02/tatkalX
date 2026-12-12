package com.tatkalx.payments;

import com.tatkalx.bookings.Booking;
import com.tatkalx.bookings.BookingRepository;
import com.tatkalx.bookings.BookingStateMachine;
import com.tatkalx.bookings.BookingStatus;
import com.tatkalx.common.ConflictException;
import com.tatkalx.common.GoneException;
import com.tatkalx.common.ResourceNotFoundException;
import com.tatkalx.holds.CapacityReservationPort;
import com.tatkalx.holds.Hold;
import com.tatkalx.holds.HoldRepository;
import com.tatkalx.holds.HoldStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final BookingStateMachine bookingStateMachine;
    private final HoldRepository holdRepository;
    private final CapacityReservationPort capacityReservationPort;
    private final PaymentGateway paymentGateway;
    private final Clock clock;

    public PaymentService(
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            BookingStateMachine bookingStateMachine,
            HoldRepository holdRepository,
            CapacityReservationPort capacityReservationPort,
            PaymentGateway paymentGateway,
            Clock clock
    ) {
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.bookingStateMachine = bookingStateMachine;
        this.holdRepository = holdRepository;
        this.capacityReservationPort = capacityReservationPort;
        this.paymentGateway = paymentGateway;
        this.clock = clock;
    }

    @Transactional(noRollbackFor = GoneException.class)
    public PaymentResult processPayment(UUID userId, UUID bookingId, PaymentStatus requestedOutcome) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found: " + bookingId));

        if (!booking.getUserId().equals(userId)) {
            throw new AccessDeniedException("You do not own this booking");
        }

        if (booking.getStatus() != BookingStatus.HELD) {
            throw new ConflictException("Booking is not in HELD status: " + booking.getStatus());
        }

        Hold hold = holdRepository.findById(booking.getHoldId())
                .orElseThrow(() -> new ResourceNotFoundException("Hold not found: " + booking.getHoldId()));

        Instant now = clock.instant();
        if (!hold.getExpiresAt().isAfter(now)) {
            hold.setStatus(HoldStatus.EXPIRED);
            bookingStateMachine.transition(booking, BookingStatus.EXPIRED);
            capacityReservationPort.release(booking.getSlotId(), booking.getSeatCount());
            throw new GoneException("Hold has expired for booking: " + bookingId);
        }

        PaymentStatus outcome = paymentGateway.processPayment(bookingId, booking.getTotalAmountCents(), requestedOutcome);
        Payment payment = paymentRepository.save(
                new Payment(UUID.randomUUID(), bookingId, booking.getTotalAmountCents(), outcome, now)
        );

        switch (outcome) {
            case SUCCESS -> {
                hold.setStatus(HoldStatus.CONSUMED);
                bookingStateMachine.transition(booking, BookingStatus.PAID);
                bookingStateMachine.transition(booking, BookingStatus.CONFIRMED);
            }
            case FAILURE -> {
                hold.setStatus(HoldStatus.RELEASED);
                bookingStateMachine.transition(booking, BookingStatus.EXPIRED);
                capacityReservationPort.release(booking.getSlotId(), booking.getSeatCount());
            }
            case TIMEOUT -> {
                // Keep Hold ACTIVE and Booking HELD so the user can retry before expiry.
            }
        }

        return new PaymentResult(
                payment.getId(),
                booking.getId(),
                payment.getAmountCents(),
                payment.getStatus(),
                booking.getStatus(),
                payment.getCreatedAt()
        );
    }

    public record PaymentResult(
            UUID paymentId,
            UUID bookingId,
            long amountCents,
            PaymentStatus status,
            BookingStatus bookingStatus,
            Instant createdAt
    ) {
    }
}
