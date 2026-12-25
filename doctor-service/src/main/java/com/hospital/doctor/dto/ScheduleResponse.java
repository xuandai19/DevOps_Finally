package com.hospital.doctor.dto;

import com.hospital.doctor.domain.WorkSchedule;
import java.time.LocalTime;
import java.util.UUID;

public record ScheduleResponse(UUID id, UUID doctorId, int dayOfWeek, LocalTime startTime, LocalTime endTime,
                               int slotMinutes) {

    public static ScheduleResponse from(WorkSchedule s) {
        return new ScheduleResponse(s.getId(), s.getDoctorId(), s.getDayOfWeek(), s.getStartTime(),
                s.getEndTime(), s.getSlotMinutes());
    }
}
