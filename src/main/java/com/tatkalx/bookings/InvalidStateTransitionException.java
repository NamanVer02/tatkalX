package com.tatkalx.bookings;

import com.tatkalx.common.ConflictException;

public class InvalidStateTransitionException extends ConflictException {

    public InvalidStateTransitionException(BookingStatus from, BookingStatus to) {
        super("Invalid booking state transition from " + from + " to " + to);
    }
}
