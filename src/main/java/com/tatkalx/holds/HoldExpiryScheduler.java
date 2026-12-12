package com.tatkalx.holds;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;

@Component
public class HoldExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryScheduler.class);

    private final HoldRepository holdRepository;
    private final HoldExpiryProcessor holdExpiryProcessor;
    private final Clock clock;

    public HoldExpiryScheduler(
            HoldRepository holdRepository,
            HoldExpiryProcessor holdExpiryProcessor,
            Clock clock) {
        this.holdRepository = holdRepository;
        this.holdExpiryProcessor = holdExpiryProcessor;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${tatkalx.holds.expiry-poll-interval-ms:30000}")
    public void sweepExpiredHolds() {
        List<Hold> expiredHolds = holdRepository.findByStatusAndExpiresAtLessThanEqual(
                HoldStatus.ACTIVE,
                clock.instant()
        );
        for (Hold hold : expiredHolds) {
            try {
                holdExpiryProcessor.expireHold(hold.getId());
            } catch (Exception ex) {
                log.error("Failed to expire hold {}", hold.getId(), ex);
            }
        }
    }
}
