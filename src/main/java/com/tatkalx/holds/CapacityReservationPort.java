package com.tatkalx.holds;

import java.util.UUID;

public interface CapacityReservationPort {
    void reserve(UUID slotId, int seatCount);
    void release(UUID slotId, int seatCount);
}
