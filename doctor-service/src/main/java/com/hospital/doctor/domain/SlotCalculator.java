package com.hospital.doctor.domain;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Sinh các khung giờ làm việc của một ngày từ lịch tuần, quy đổi theo múi giờ phòng khám. */
public final class SlotCalculator {

    private SlotCalculator() {
    }

    public static List<TimeSlot> compute(LocalDate date, List<WorkSchedule> schedules, ZoneId clinicZone) {
        int dayOfWeek = date.getDayOfWeek().getValue();
        List<TimeSlot> slots = new ArrayList<>();
        schedules.stream()
                .filter(s -> s.getDayOfWeek() == dayOfWeek)
                .sorted(Comparator.comparing(WorkSchedule::getStartTime))
                .forEach(s -> addSlots(slots, date, s, clinicZone));
        return slots;
    }

    private static void addSlots(List<TimeSlot> slots, LocalDate date, WorkSchedule schedule, ZoneId zone) {
        int step = schedule.getSlotMinutes();
        int endMinute = schedule.getEndTime().toSecondOfDay() / 60;
        // Tính bằng số phút trong ngày để không bị "quấn vòng" qua nửa đêm của LocalTime.
        for (int minute = schedule.getStartTime().toSecondOfDay() / 60; minute + step <= endMinute;
             minute += step) {
            slots.add(new TimeSlot(
                    date.atStartOfDay(zone).plusMinutes(minute).toInstant(),
                    date.atStartOfDay(zone).plusMinutes(minute + step).toInstant()));
        }
    }
}
