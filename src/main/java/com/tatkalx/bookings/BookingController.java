package com.tatkalx.bookings;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final BookingService bookingService;
    private final BookingCancellationService bookingCancellationService;

    public BookingController(
            BookingService bookingService,
            BookingCancellationService bookingCancellationService
    ) {
        this.bookingService = bookingService;
        this.bookingCancellationService = bookingCancellationService;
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

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('USER', 'OPERATOR')")
    public ResponseEntity<CancelBookingResponse> cancelBooking(
            @PathVariable UUID id,
            Authentication authentication
    ) {
        UUID userId = (UUID) authentication.getPrincipal();
        BookingCancellationService.CancelResult result = bookingCancellationService.cancelBooking(userId, id);
        return ResponseEntity.ok(new CancelBookingResponse(
                result.bookingId(),
                result.status(),
                result.updatedAt()
        ));
    }

    public record CancelBookingResponse(UUID bookingId, BookingStatus status, Instant updatedAt) {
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
