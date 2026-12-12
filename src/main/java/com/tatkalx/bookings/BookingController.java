package com.tatkalx.bookings;

import org.springframework.data.domain.Page;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping
    public Page<BookingHistoryResponse> getMyBookings(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        UUID userId = (UUID) authentication.getPrincipal();
        return bookingService.getBookingHistory(userId, page, size)
                .map(BookingHistoryResponse::from);
    }

    public record BookingHistoryResponse(
            UUID bookingId,
            UUID slotId,
            int seatCount,
            long totalAmountCents,
            String status,
            Instant createdAt,
            Instant holdExpiresAt
    ) {
        public static BookingHistoryResponse from(BookingRepository.BookingHistoryProjection p) {
            return new BookingHistoryResponse(
                    p.getBookingId(),
                    p.getSlotId(),
                    p.getSeatCount(),
                    p.getTotalAmountCents(),
                    p.getStatus(),
                    p.getCreatedAt(),
                    p.getHoldExpiresAt()
            );
        }
    }
}
