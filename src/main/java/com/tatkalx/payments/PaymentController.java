package com.tatkalx.payments;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('USER', 'OPERATOR')")
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody PaymentRequest request,
            @RequestHeader(value = "X-Mock-Payment-Outcome", required = false) PaymentStatus headerOutcome,
            Authentication authentication
    ) {
        UUID userId = (UUID) authentication.getPrincipal();
        PaymentStatus effectiveOutcome = request.mockOutcome() != null ? request.mockOutcome() : headerOutcome;
        PaymentService.PaymentResult result = paymentService.processPayment(userId, request.bookingId(), effectiveOutcome);
        return ResponseEntity.ok(new PaymentResponse(
                result.paymentId(),
                result.bookingId(),
                result.amountCents(),
                result.status(),
                result.bookingStatus(),
                result.createdAt()
        ));
    }

    public record PaymentRequest(
            @NotNull UUID bookingId,
            PaymentStatus mockOutcome
    ) {
    }

    public record PaymentResponse(
            UUID paymentId,
            UUID bookingId,
            long amountCents,
            PaymentStatus status,
            com.tatkalx.bookings.BookingStatus bookingStatus,
            Instant createdAt
    ) {
    }
}
