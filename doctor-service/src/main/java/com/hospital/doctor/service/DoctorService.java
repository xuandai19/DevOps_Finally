package com.hospital.doctor.service;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.error.BusinessException;
import com.hospital.doctor.domain.Doctor;
import com.hospital.doctor.domain.SlotCalculator;
import com.hospital.doctor.domain.WorkSchedule;
import com.hospital.doctor.dto.DoctorRequest;
import com.hospital.doctor.dto.DoctorResponse;
import com.hospital.doctor.dto.ScheduleRequest;
import com.hospital.doctor.dto.ScheduleResponse;
import com.hospital.doctor.dto.SlotResponse;
import com.hospital.doctor.repository.DoctorRepository;
import com.hospital.doctor.repository.WorkScheduleRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DoctorService {

    private static final Logger LOG = LoggerFactory.getLogger(DoctorService.class);

    private final DoctorRepository doctors;
    private final WorkScheduleRepository schedules;
    private final ZoneId clinicZone;

    public DoctorService(DoctorRepository doctors, WorkScheduleRepository schedules,
                         @Value("${app.clinic-zone}") String clinicZone) {
        this.doctors = doctors;
        this.schedules = schedules;
        this.clinicZone = ZoneId.of(clinicZone);
    }

    @Transactional
    public DoctorResponse create(DoctorRequest request) {
        String code = String.format("BS%06d", doctors.nextCodeValue());
        Doctor doctor = new Doctor(code, request.fullName(), request.specialty(), request.email(),
                request.phone(), request.consultationFee());
        doctors.save(doctor);
        LOG.info("doctor_created doctorId={} code={} specialty={}", doctor.getId(), code, doctor.getSpecialty());
        return DoctorResponse.from(doctor);
    }

    @Transactional(readOnly = true)
    public DoctorResponse get(UUID id) {
        return DoctorResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<DoctorResponse> list(String specialty, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by("fullName"));
        Page<Doctor> result = (specialty == null || specialty.isBlank())
                ? doctors.findByActiveTrue(pageRequest)
                : doctors.searchActiveBySpecialty(specialty.trim(), pageRequest);
        return PageResponse.of(result, DoctorResponse::from);
    }

    @Transactional
    public ScheduleResponse addSchedule(UUID doctorId, ScheduleRequest request) {
        doctors.findByIdForUpdate(doctorId).orElseThrow(() -> notFound(doctorId));
        if (!request.endTime().isAfter(request.startTime())) {
            throw BusinessException.badRequest("SCHEDULE_INVALID_RANGE", "Giờ kết thúc phải sau giờ bắt đầu");
        }
        long windowMinutes = java.time.Duration.between(request.startTime(), request.endTime()).toMinutes();
        if (windowMinutes < request.slotMinutes()) {
            throw BusinessException.badRequest("SCHEDULE_TOO_SHORT", "Ca làm việc ngắn hơn một khung khám");
        }
        boolean overlaps = schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId).stream()
                .anyMatch(s -> s.overlaps(request.dayOfWeek(), request.startTime(), request.endTime()));
        if (overlaps) {
            throw BusinessException.conflict("SCHEDULE_OVERLAP", "Ca làm việc bị trùng với ca đã có");
        }
        WorkSchedule schedule = new WorkSchedule(doctorId, request.dayOfWeek(), request.startTime(),
                request.endTime(), request.slotMinutes());
        schedules.save(schedule);
        LOG.info("schedule_added doctorId={} dayOfWeek={}", doctorId, request.dayOfWeek());
        return ScheduleResponse.from(schedule);
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> listSchedules(UUID doctorId) {
        find(doctorId);
        return schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId).stream()
                .map(ScheduleResponse::from).toList();
    }

    /** Các khung giờ làm việc của bác sĩ trong ngày (chưa trừ lịch đã đặt; việc đó thuộc Appointment Service). */
    @Transactional(readOnly = true)
    public List<SlotResponse> workingSlots(UUID doctorId, LocalDate date) {
        Doctor doctor = find(doctorId);
        if (!doctor.isActive()) {
            return List.of();
        }
        return SlotCalculator.compute(date, schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctorId),
                clinicZone).stream().map(SlotResponse::from).toList();
    }

    private Doctor find(UUID id) {
        return doctors.findById(id).orElseThrow(() -> notFound(id));
    }

    private static BusinessException notFound(UUID id) {
        return BusinessException.notFound("DOCTOR_NOT_FOUND", "Không tìm thấy bác sĩ " + id);
    }
}
