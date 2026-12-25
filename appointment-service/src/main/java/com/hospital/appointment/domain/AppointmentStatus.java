package com.hospital.appointment.domain;

import java.util.List;

public enum AppointmentStatus {
    BOOKED, CONFIRMED, CANCELLED, COMPLETED;

    /** Các trạng thái đang chiếm khung giờ của bác sĩ/bệnh nhân. */
    public static final List<AppointmentStatus> ACTIVE = List.of(BOOKED, CONFIRMED);
}
