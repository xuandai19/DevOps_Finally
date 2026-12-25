package com.hospital.doctor.repository;

import com.hospital.doctor.domain.WorkSchedule;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkScheduleRepository extends JpaRepository<WorkSchedule, UUID> {

    List<WorkSchedule> findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(UUID doctorId);
}
