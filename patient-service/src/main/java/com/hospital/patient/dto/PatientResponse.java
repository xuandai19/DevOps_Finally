package com.hospital.patient.dto;

import com.hospital.patient.domain.Gender;
import com.hospital.patient.domain.Patient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record PatientResponse(UUID id, String patientCode, String fullName, LocalDate dateOfBirth, Gender gender,
                              String phone, String email, String address, Instant createdAt) {

    public static PatientResponse from(Patient p) {
        return new PatientResponse(p.getId(), p.getPatientCode(), p.getFullName(), p.getDateOfBirth(),
                p.getGender(), p.getPhone(), p.getEmail(), p.getAddress(), p.getCreatedAt());
    }
}
