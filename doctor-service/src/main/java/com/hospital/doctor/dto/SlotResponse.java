package com.hospital.doctor.dto;

import com.hospital.doctor.domain.TimeSlot;
import java.time.Instant;

public record SlotResponse(Instant start, Instant end) {

    public static SlotResponse from(TimeSlot slot) {
        return new SlotResponse(slot.start(), slot.end());
    }
}
