package com.tatkalx.bookings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingEventPublisher implements BookingEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingEventPublisher.class);

    @Override
    public void publishTransition(Booking booking, BookingStatus from, BookingStatus to) {
        log.info("Booking transitioned: bookingId={}, userId={}, slotId={}, from={}, to={}",
                booking.getId(), booking.getUserId(), booking.getSlotId(), from, to);
    }
}
