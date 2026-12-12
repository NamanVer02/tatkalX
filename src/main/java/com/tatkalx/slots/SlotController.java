package com.tatkalx.slots;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/slots")
public class SlotController {

    private final SlotService slotService;

    public SlotController(SlotService slotService) {
        this.slotService = slotService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERATOR')")
    public SlotResponse createSlot(@Valid @RequestBody CreateSlotRequest request) {
        Slot slot = slotService.createSlot(
                request.title(),
                request.startTime(),
                request.endTime(),
                request.totalCapacity(),
                request.priceCents()
        );
        return SlotResponse.from(slot);
    }

    @GetMapping
    public Page<SlotResponse> browseSlots(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return slotService.browseUpcomingSlots(page, size).map(SlotResponse::from);
    }

    @GetMapping("/{id}")
    public SlotResponse getSlot(@PathVariable UUID id) {
        return SlotResponse.from(slotService.getSlotById(id));
    }

    public record CreateSlotRequest(
            @NotBlank String title,
            @NotNull Instant startTime,
            @NotNull Instant endTime,
            @Min(1) int totalCapacity,
            @Min(0) long priceCents
    ) {
    }

    public record SlotResponse(
            UUID id,
            String title,
            Instant startTime,
            Instant endTime,
            int totalCapacity,
            int availableCapacity,
            long priceCents,
            Instant createdAt
    ) {
        public static SlotResponse from(Slot slot) {
            return new SlotResponse(
                    slot.getId(),
                    slot.getTitle(),
                    slot.getStartTime(),
                    slot.getEndTime(),
                    slot.getTotalCapacity(),
                    slot.getAvailableCapacity(),
                    slot.getPriceCents(),
                    slot.getCreatedAt()
            );
        }
    }
}
