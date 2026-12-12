package com.tatkalx.bookings;

public interface BookingEventPublisher {
    void publishTransition(Booking booking, BookingStatus from, BookingStatus to);
}
