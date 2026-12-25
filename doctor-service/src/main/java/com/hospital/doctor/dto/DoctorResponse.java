package com.hospital.doctor.dto;

import com.hospital.doctor.domain.Doctor;
import java.math.BigDecimal;
import java.util.UUID;

public record DoctorResponse(UUID id, String doctorCode, String fullName, String specialty, String email,
                             String phone, BigDecimal consultationFee, boolean active) {

    public static DoctorResponse from(Doctor d) {
        return new DoctorResponse(d.getId(), d.getDoctorCode(), d.getFullName(), d.getSpecialty(), d.getEmail(),
                d.getPhone(), d.getConsultationFee(), d.isActive());
    }
}
