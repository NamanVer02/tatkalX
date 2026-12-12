package com.tatkalx.payments;

import java.util.UUID;

public interface PaymentGateway {
    PaymentStatus processPayment(UUID bookingId, long amountCents, PaymentStatus requestedOutcome);
}
