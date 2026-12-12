package com.tatkalx.slots;

import com.tatkalx.common.BadRequestException;
import com.tatkalx.common.ResourceNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class SlotService {

    private final SlotRepository slotRepository;
    private final Clock clock;

    public SlotService(SlotRepository slotRepository, Clock clock) {
        this.slotRepository = slotRepository;
        this.clock = clock;
    }

    @Transactional
    public Slot createSlot(String title, Instant startTime, Instant endTime, int totalCapacity, long priceCents) {
        Instant now = clock.instant();
        if (!startTime.isAfter(now)) {
            throw new BadRequestException("startTime must be in the future");
        }
        if (!endTime.isAfter(startTime)) {
            throw new BadRequestException("endTime must be after startTime");
        }
        Slot slot = new Slot(
                UUID.randomUUID(),
                title.trim(),
                startTime,
                endTime,
                totalCapacity,
                totalCapacity,
                priceCents,
                now
        );
        return slotRepository.save(slot);
    }

    @Transactional(readOnly = true)
    public Page<Slot> browseUpcomingSlots(int page, int size) {
        int clampedPage = Math.max(0, page);
        int clampedSize = Math.min(100, Math.max(1, size));
        PageRequest pageable = PageRequest.of(clampedPage, clampedSize, Sort.by(Sort.Direction.ASC, "startTime"));
        return slotRepository.findByStartTimeAfterAndAvailableCapacityGreaterThan(clock.instant(), 0, pageable);
    }

    @Transactional(readOnly = true)
    public Slot getSlotById(UUID id) {
        return slotRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Slot not found: " + id));
    }
}
