package com.hospital.doctor.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "doctors")
public class Doctor {

    @Id
    private UUID id;

    @Column(name = "doctor_code", nullable = false, updatable = false)
    private String doctorCode;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String specialty;

    private String email;

    private String phone;

    @Column(name = "consultation_fee", nullable = false)
    private BigDecimal consultationFee;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Doctor() {
    }

    public Doctor(String doctorCode, String fullName, String specialty, String email, String phone,
                  BigDecimal consultationFee) {
        this.id = UUID.randomUUID();
        this.doctorCode = doctorCode;
        this.fullName = fullName;
        this.specialty = specialty;
        this.email = email;
        this.phone = phone;
        this.consultationFee = consultationFee;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getDoctorCode() {
        return doctorCode;
    }

    public String getFullName() {
        return fullName;
    }

    public String getSpecialty() {
        return specialty;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public BigDecimal getConsultationFee() {
        return consultationFee;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
