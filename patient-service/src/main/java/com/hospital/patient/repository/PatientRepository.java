package com.hospital.patient.repository;

import com.hospital.patient.domain.Patient;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PatientRepository extends JpaRepository<Patient, UUID> {

    boolean existsByPhone(String phone);

    boolean existsByPhoneAndIdNot(String phone, UUID id);

    @Query(value = "SELECT nextval('patient_code_seq')", nativeQuery = true)
    Long nextCodeValue();

    @Query("select p from Patient p where lower(p.fullName) like lower(concat('%', :kw, '%')) "
            + "or p.phone like concat('%', :kw, '%') or p.patientCode = :kw")
    Page<Patient> search(@Param("kw") String keyword, Pageable pageable);
}
