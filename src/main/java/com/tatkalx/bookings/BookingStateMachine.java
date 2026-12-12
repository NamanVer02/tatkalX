package com.tatkalx.bookings;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
public class BookingStateMachine {

    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED_TRANSITIONS = Map.of(
            BookingStatus.HELD, Set.of(BookingStatus.PAID, BookingStatus.EXPIRED, BookingStatus.CANCELLED),
            BookingStatus.PAID, Set.of(BookingStatus.CONFIRMED),
            BookingStatus.CONFIRMED, Set.of(BookingStatus.CANCELLED),
            BookingStatus.EXPIRED, Set.of(),
            BookingStatus.CANCELLED, Set.of()
    );

    private final Clock clock;
    private final BookingEventPublisher eventPublisher;

    public BookingStateMachine(Clock clock, BookingEventPublisher eventPublisher) {
        this.clock = clock;
        this.eventPublisher = eventPublisher;
    }

    public void transition(Booking booking, BookingStatus target) {
        BookingStatus current = booking.getStatus();
        Set<BookingStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new InvalidStateTransitionException(current, target);
        }
        booking.updateStatus(target, clock.instant());
        eventPublisher.publishTransition(booking, current, target);
    }
}
