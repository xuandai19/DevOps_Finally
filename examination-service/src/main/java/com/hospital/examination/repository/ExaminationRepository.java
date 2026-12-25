package com.hospital.examination.repository;

import com.hospital.examination.domain.Examination;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExaminationRepository extends JpaRepository<Examination, UUID> {

    boolean existsByAppointmentId(UUID appointmentId);

    Page<Examination> findByPatientId(UUID patientId, Pageable pageable);

    Page<Examination> findByPatientIdAndDoctorId(UUID patientId, UUID doctorId, Pageable pageable);
}
