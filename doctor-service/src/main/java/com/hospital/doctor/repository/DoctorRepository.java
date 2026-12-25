package com.hospital.doctor.repository;

import com.hospital.doctor.domain.Doctor;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoctorRepository extends JpaRepository<Doctor, UUID> {

    @Query(value = "SELECT nextval('doctor_code_seq')", nativeQuery = true)
    Long nextCodeValue();

    /** Khóa dòng bác sĩ để hai request thêm ca đồng thời không cùng vượt qua bước kiểm tra giao nhau. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Doctor d where d.id = :id")
    Optional<Doctor> findByIdForUpdate(@Param("id") UUID id);

    Page<Doctor> findByActiveTrue(Pageable pageable);

    @Query("select d from Doctor d where d.active = true and lower(d.specialty) like lower(concat('%', :specialty, '%'))")
    Page<Doctor> searchActiveBySpecialty(@Param("specialty") String specialty, Pageable pageable);
}
