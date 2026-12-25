package com.hospital.examination.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Kết quả khám mô phỏng (dữ liệu giả lập, không phải hồ sơ sức khỏe thật). */
@Entity
@Table(name = "examinations")
public class Examination {

    @Id
    private UUID id;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private UUID doctorId;

    private String symptoms;

    @Column(nullable = false)
    private String diagnosis;

    private String prescription;

    @Column(name = "service_fee", nullable = false)
    private BigDecimal serviceFee;

    @Column(nullable = false)
    private String currency;

    @Column(name = "examined_at", nullable = false)
    private Instant examinedAt;

    protected Examination() {
    }

    public Examination(UUID appointmentId, UUID patientId, UUID doctorId, String symptoms, String diagnosis,
                       String prescription, BigDecimal serviceFee, String currency) {
        this.id = UUID.randomUUID();
        this.appointmentId = appointmentId;
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.symptoms = symptoms;
        this.diagnosis = diagnosis;
        this.prescription = prescription;
        this.serviceFee = serviceFee;
        this.currency = currency;
        this.examinedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getDoctorId() {
        return doctorId;
    }

    public String getSymptoms() {
        return symptoms;
    }

    public String getDiagnosis() {
        return diagnosis;
    }

    public String getPrescription() {
        return prescription;
    }

    public BigDecimal getServiceFee() {
        return serviceFee;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getExaminedAt() {
        return examinedAt;
    }
}
