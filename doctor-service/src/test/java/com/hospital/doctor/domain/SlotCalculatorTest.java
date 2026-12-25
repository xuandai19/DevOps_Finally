package com.hospital.doctor.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SlotCalculatorTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final UUID DOCTOR = UUID.randomUUID();
    // 2026-12-21 là Thứ Hai (ISO day 1).
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

    @Test
    void generatesFixedLengthSlotsInsideShift() {
        List<WorkSchedule> schedules = List.of(
                new WorkSchedule(DOCTOR, 1, LocalTime.of(8, 0), LocalTime.of(10, 0), 30));

        List<TimeSlot> slots = SlotCalculator.compute(MONDAY, schedules, ZONE);

        assertThat(slots).hasSize(4);
        // 08:00 giờ Việt Nam (UTC+7) = 01:00Z
        assertThat(slots.get(0).start()).isEqualTo(Instant.parse("2026-12-21T01:00:00Z"));
        assertThat(slots.get(0).end()).isEqualTo(Instant.parse("2026-12-21T01:30:00Z"));
        assertThat(slots.get(3).end()).isEqualTo(Instant.parse("2026-12-21T03:00:00Z"));
    }

    @Test
    void dropsTrailingPartialSlot() {
        List<WorkSchedule> schedules = List.of(
                new WorkSchedule(DOCTOR, 1, LocalTime.of(8, 0), LocalTime.of(9, 45), 30));

        assertThat(SlotCalculator.compute(MONDAY, schedules, ZONE)).hasSize(3);
    }

    @Test
    void ignoresSchedulesOfOtherWeekdays() {
        List<WorkSchedule> schedules = List.of(
                new WorkSchedule(DOCTOR, 2, LocalTime.of(8, 0), LocalTime.of(10, 0), 30));

        assertThat(SlotCalculator.compute(MONDAY, schedules, ZONE)).isEmpty();
    }

    @Test
    void doesNotWrapAroundMidnight() {
        List<WorkSchedule> schedules = List.of(
                new WorkSchedule(DOCTOR, 1, LocalTime.of(22, 0), LocalTime.of(23, 30), 60));

        assertThat(SlotCalculator.compute(MONDAY, schedules, ZONE)).hasSize(1);
    }

    @Test
    void mergesMorningAndAfternoonShiftsInOrder() {
        List<WorkSchedule> schedules = List.of(
                new WorkSchedule(DOCTOR, 1, LocalTime.of(13, 0), LocalTime.of(14, 0), 30),
                new WorkSchedule(DOCTOR, 1, LocalTime.of(8, 0), LocalTime.of(9, 0), 30));

        List<TimeSlot> slots = SlotCalculator.compute(MONDAY, schedules, ZONE);

        assertThat(slots).hasSize(4);
        assertThat(slots.get(0).start()).isBefore(slots.get(2).start());
    }
}
