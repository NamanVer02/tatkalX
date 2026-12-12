package com.tatkalx.holds;

import com.tatkalx.bookings.BookingStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/holds")
public class HoldController {

    private final HoldService holdService;

    public HoldController(HoldService holdService) {
        this.holdService = holdService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('USER', 'OPERATOR')")
    public HoldResponse placeHold(
            Authentication authentication,
            @Valid @RequestBody PlaceHoldRequest request) {
        UUID userId = (UUID) authentication.getPrincipal();
        HoldService.PlaceHoldResult result = holdService.placeHold(userId, request.slotId(), request.seatCount());
        return new HoldResponse(
                result.holdId(),
                result.bookingId(),
                result.expiresAt(),
                result.status()
        );
    }

    public record PlaceHoldRequest(
            @NotNull UUID slotId,
            int seatCount
    ) {
    }

    public record HoldResponse(
            UUID holdId,
            UUID bookingId,
            Instant expiresAt,
            BookingStatus status
    ) {
    }
}
