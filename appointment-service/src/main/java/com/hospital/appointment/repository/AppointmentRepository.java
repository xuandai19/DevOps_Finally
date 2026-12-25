package com.hospital.appointment.repository;

import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.domain.AppointmentStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID>,
        JpaSpecificationExecutor<Appointment> {

    /** Có lịch đang hiệu lực của bác sĩ giao với [start, end) hay không (bỏ qua lịch excludeId). */
    @Query("select count(a) > 0 from Appointment a where a.doctorId = :doctorId and a.status in :statuses "
            + "and a.slotStart < :end and a.slotEnd > :start and a.id <> :excludeId")
    boolean existsDoctorOverlap(@Param("doctorId") UUID doctorId, @Param("start") Instant start,
                                @Param("end") Instant end,
                                @Param("statuses") Collection<AppointmentStatus> statuses,
                                @Param("excludeId") UUID excludeId);

    @Query("select count(a) > 0 from Appointment a where a.patientId = :patientId and a.status in :statuses "
            + "and a.slotStart < :end and a.slotEnd > :start and a.id <> :excludeId")
    boolean existsPatientOverlap(@Param("patientId") UUID patientId, @Param("start") Instant start,
                                 @Param("end") Instant end,
                                 @Param("statuses") Collection<AppointmentStatus> statuses,
                                 @Param("excludeId") UUID excludeId);

    @Query("select a from Appointment a where a.doctorId = :doctorId and a.status in :statuses "
            + "and a.slotStart < :to and a.slotEnd > :from")
    List<Appointment> findActiveInRange(@Param("doctorId") UUID doctorId,
                                        @Param("statuses") Collection<AppointmentStatus> statuses,
                                        @Param("from") Instant from, @Param("to") Instant to);

    /** Khóa tư vấn theo transaction: tuần tự hóa các lượt đặt cùng bác sĩ/bệnh nhân; tự nhả khi commit/rollback. */
    @Query(value = "SELECT count(*) FROM pg_advisory_xact_lock(hashtextextended(:key, 0))", nativeQuery = true)
    long lockSchedule(@Param("key") String key);
}
