package com.hospital.doctor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalTime;
import java.util.UUID;

/** Ca làm việc lặp lại hằng tuần của bác sĩ (dayOfWeek theo ISO: 1 = Thứ Hai ... 7 = Chủ Nhật). */
@Entity
@Table(name = "work_schedules")
public class WorkSchedule {

    @Id
    private UUID id;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "slot_minutes", nullable = false)
    private int slotMinutes;

    protected WorkSchedule() {
    }

    public WorkSchedule(UUID doctorId, int dayOfWeek, LocalTime startTime, LocalTime endTime, int slotMinutes) {
        this.id = UUID.randomUUID();
        this.doctorId = doctorId;
        this.dayOfWeek = dayOfWeek;
        this.startTime = startTime;
        this.endTime = endTime;
        this.slotMinutes = slotMinutes;
    }

    public boolean overlaps(int otherDayOfWeek, LocalTime otherStart, LocalTime otherEnd) {
        return dayOfWeek == otherDayOfWeek && startTime.isBefore(otherEnd) && otherStart.isBefore(endTime);
    }

    public UUID getId() {
        return id;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public int getDayOfWeek() {
        return dayOfWeek;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public int getSlotMinutes() {
        return slotMinutes;
    }
}
