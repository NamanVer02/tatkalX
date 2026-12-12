package com.tatkalx.holds;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface HoldRepository extends JpaRepository<Hold, UUID> {
    List<Hold> findByStatusAndExpiresAtLessThanEqual(HoldStatus status, Instant now);
}
