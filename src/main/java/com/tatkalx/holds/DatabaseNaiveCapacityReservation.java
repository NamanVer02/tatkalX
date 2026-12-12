package com.tatkalx.holds;

import com.tatkalx.common.ConflictException;
import com.tatkalx.common.ResourceNotFoundException;
import com.tatkalx.slots.Slot;
import com.tatkalx.slots.SlotRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
public class DatabaseNaiveCapacityReservation implements CapacityReservationPort {

    private final SlotRepository slotRepository;

    public DatabaseNaiveCapacityReservation(SlotRepository slotRepository) {
        this.slotRepository = slotRepository;
    }

    @Override
    @Transactional
    public void reserve(UUID slotId, int seatCount) {
        Slot slot = slotRepository.findById(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        if (slot.getAvailableCapacity() < seatCount) {
            throw new ConflictException("Insufficient capacity for slot: " + slotId);
        }
        slot.setAvailableCapacity(slot.getAvailableCapacity() - seatCount);
        slotRepository.save(slot);
    }

    @Override
    @Transactional
    public void release(UUID slotId, int seatCount) {
        Slot slot = slotRepository.findById(slotId)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + slotId));
        int updated = Math.min(slot.getTotalCapacity(), slot.getAvailableCapacity() + seatCount);
        slot.setAvailableCapacity(updated);
        slotRepository.save(slot);
    }
}
