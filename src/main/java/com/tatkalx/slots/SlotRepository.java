package com.tatkalx.slots;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.UUID;

public interface SlotRepository extends JpaRepository<Slot, UUID> {
    Page<Slot> findByStartTimeAfterAndAvailableCapacityGreaterThan(
            Instant now,
            int minAvailableCapacity,
            Pageable pageable);
}
