package com.hospital.appointment.domain;

import com.hospital.common.error.BusinessException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** Lịch hẹn khám; các phương thức chuyển trạng thái đảm bảo vòng đời hợp lệ. */
@Entity
@Table(name = "appointments")
public class Appointment {

    @Id
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    @Column(name = "slot_start", nullable = false)
    private Instant slotStart;

    @Column(name = "slot_end", nullable = false)
    private Instant slotEnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AppointmentStatus status;

    private String reason;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Appointment() {
    }

    public Appointment(UUID patientId, UUID doctorId, Instant slotStart, Instant slotEnd, String reason) {
        this.id = UUID.randomUUID();
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.slotStart = slotStart;
        this.slotEnd = slotEnd;
        this.reason = reason;
        this.status = AppointmentStatus.BOOKED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    /** BOOKED → CONFIRMED. Trả về false nếu đã CONFIRMED (gọi lặp lại vô hại). */
    public boolean confirm() {
        if (status == AppointmentStatus.CONFIRMED) {
            return false;
        }
        requireStatus(AppointmentStatus.BOOKED);
        status = AppointmentStatus.CONFIRMED;
        touch();
        return true;
    }

    /** BOOKED/CONFIRMED → CANCELLED. Trả về false nếu đã CANCELLED. */
    public boolean cancel(String cancelReason) {
        if (status == AppointmentStatus.CANCELLED) {
            return false;
        }
        requireStatus(AppointmentStatus.BOOKED, AppointmentStatus.CONFIRMED);
        status = AppointmentStatus.CANCELLED;
        this.cancelReason = cancelReason;
        touch();
        return true;
    }

    /** Đổi khung giờ; lịch quay về BOOKED để xác nhận lại. */
    public void reschedule(Instant newStart, Instant newEnd) {
        requireStatus(AppointmentStatus.BOOKED, AppointmentStatus.CONFIRMED);
        this.slotStart = newStart;
        this.slotEnd = newEnd;
        this.status = AppointmentStatus.BOOKED;
        touch();
    }

    /** BOOKED/CONFIRMED → COMPLETED. Trả về false nếu đã COMPLETED. */
    public boolean complete() {
        if (status == AppointmentStatus.COMPLETED) {
            return false;
        }
        requireStatus(AppointmentStatus.BOOKED, AppointmentStatus.CONFIRMED);
        status = AppointmentStatus.COMPLETED;
        touch();
        return true;
    }

    /** Giao nhau theo khoảng nửa mở [start, end): 08:00–09:00 và 09:00–10:00 không chồng lấn. */
    public boolean overlaps(Instant start, Instant end) {
        return slotStart.isBefore(end) && start.isBefore(slotEnd);
    }

    private void requireStatus(AppointmentStatus... allowed) {
        for (AppointmentStatus candidate : allowed) {
            if (status == candidate) {
                return;
            }
        }
        throw BusinessException.conflict("INVALID_STATE_TRANSITION",
                "Lịch hẹn đang ở trạng thái " + status + " nên không thể thực hiện thao tác này");
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public Instant getSlotStart() {
        return slotStart;
    }

    public Instant getSlotEnd() {
        return slotEnd;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
