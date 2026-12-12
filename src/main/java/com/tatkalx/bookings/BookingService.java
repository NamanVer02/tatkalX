package com.tatkalx.bookings;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final Clock clock;

    public BookingService(BookingRepository bookingRepository, Clock clock) {
        this.bookingRepository = bookingRepository;
        this.clock = clock;
    }

    @Transactional
    public Booking createHeldBooking(
            UUID userId,
            UUID slotId,
            UUID holdId,
            int seatCount,
            long totalAmountCents) {
        Instant now = clock.instant();
        Booking booking = new Booking(
                UUID.randomUUID(),
                userId,
                slotId,
                holdId,
                seatCount,
                totalAmountCents,
                BookingStatus.HELD,
                now,
                now
        );
        return bookingRepository.save(booking);
    }

    @Transactional(readOnly = true)
    public Page<BookingRepository.BookingHistoryProjection> getBookingHistory(UUID userId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        return bookingRepository.findHistoryByUserId(userId, PageRequest.of(safePage, safeSize));
    }
}
