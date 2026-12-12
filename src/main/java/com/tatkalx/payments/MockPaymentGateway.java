package com.tatkalx.payments;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class MockPaymentGateway implements PaymentGateway {

    @Override
    public PaymentStatus processPayment(UUID bookingId, long amountCents, PaymentStatus requestedOutcome) {
        return requestedOutcome != null ? requestedOutcome : PaymentStatus.SUCCESS;
    }
}
