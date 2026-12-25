package com.hospital.appointment.service;

import com.hospital.appointment.client.DoctorClient;
import com.hospital.appointment.client.PatientClient;
import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.domain.AppointmentStatus;
import com.hospital.appointment.dto.AppointmentResponse;
import com.hospital.appointment.dto.CreateAppointmentRequest;
import com.hospital.appointment.dto.SlotView;
import com.hospital.appointment.repository.AppointmentRepository;
import com.hospital.common.dto.PageResponse;
import com.hospital.common.error.BusinessException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Điều phối: xác thực qua REST (ngoài transaction) rồi giao AppointmentWriter ghi dữ liệu. */
@Service
public class AppointmentService {

    private final PatientClient patients;
    private final DoctorClient doctors;
    private final AppointmentWriter writer;
    private final AppointmentRepository repository;
    private final ZoneId clinicZone;

    public AppointmentService(PatientClient patients, DoctorClient doctors, AppointmentWriter writer,
                              AppointmentRepository repository, @Value("${app.clinic-zone}") String clinicZone) {
        this.patients = patients;
        this.doctors = doctors;
        this.writer = writer;
        this.repository = repository;
        this.clinicZone = ZoneId.of(clinicZone);
    }

    public AppointmentResponse create(CreateAppointmentRequest request) {
        return book(prepare(request));
    }

    /** Xác thực qua REST (không giữ transaction) và xác định ranh giới khung giờ. */
    public PreparedBooking prepare(CreateAppointmentRequest request) {
        requireFuture(request.slotStart());
        patients.requireExists(request.patientId());
        doctors.requireActiveDoctor(request.doctorId());
        SlotView slot = requireWorkingSlot(request.doctorId(), request.slotStart());
        return new PreparedBooking(request.patientId(), request.doctorId(), slot.start(), slot.end(),
                request.reason());
    }

    /** Phần ghi DB; được IdempotencyService gọi trong transaction của nó. */
    public AppointmentResponse book(PreparedBooking booking) {
        Appointment created = writer.create(booking.patientId(), booking.doctorId(), booking.start(),
                booking.end(), booking.reason());
        return AppointmentResponse.from(created);
    }

    public record PreparedBooking(UUID patientId, UUID doctorId, Instant start, Instant end, String reason) {
    }

    public AppointmentResponse reschedule(UUID id, Instant newSlotStart) {
        requireFuture(newSlotStart);
        Appointment existing = repository.findById(id).orElseThrow(() -> BusinessException.notFound(
                "APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch hẹn " + id));
        SlotView slot = requireWorkingSlot(existing.getDoctorId(), newSlotStart);
        return AppointmentResponse.from(writer.reschedule(id, slot.start(), slot.end()));
    }

    public AppointmentResponse confirm(UUID id) {
        return AppointmentResponse.from(writer.confirm(id));
    }

    public AppointmentResponse cancel(UUID id, String reason) {
        return AppointmentResponse.from(writer.cancel(id, reason));
    }

    @Transactional(readOnly = true)
    public AppointmentResponse get(UUID id) {
        return repository.findById(id).map(AppointmentResponse::from).orElseThrow(
                () -> BusinessException.notFound("APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch hẹn " + id));
    }

    @Transactional(readOnly = true)
    public PageResponse<AppointmentResponse> list(UUID patientId, UUID doctorId, AppointmentStatus status,
                                                  int page, int size) {
        Specification<Appointment> spec = (root, query, cb) -> cb.conjunction();
        if (patientId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("patientId"), patientId));
        }
        if (doctorId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("doctorId"), doctorId));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "slotStart"));
        Page<Appointment> result = repository.findAll(spec, pageRequest);
        return PageResponse.of(result, AppointmentResponse::from);
    }

    /** Khung giờ trống = giờ làm việc của bác sĩ trừ các lịch đang hiệu lực và các giờ đã qua. */
    @Transactional(readOnly = true)
    public List<SlotView> availableSlots(UUID doctorId, LocalDate date) {
        List<SlotView> working = doctors.workingSlots(doctorId, date);
        Instant from = date.atStartOfDay(clinicZone).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(clinicZone).toInstant();
        List<Appointment> busy = repository.findActiveInRange(doctorId, AppointmentStatus.ACTIVE, from, to);
        Instant now = Instant.now();
        return working.stream()
                .filter(s -> s.start().isAfter(now)
                        && busy.stream().noneMatch(a -> a.overlaps(s.start(), s.end())))
                .toList();
    }

    private SlotView requireWorkingSlot(UUID doctorId, Instant start) {
        return doctors.findWorkingSlot(doctorId, start).orElseThrow(() -> BusinessException.unprocessable(
                "SLOT_NOT_AVAILABLE", "Thời điểm này không nằm trong khung giờ làm việc của bác sĩ"));
    }

    private static void requireFuture(Instant start) {
        if (!start.isAfter(Instant.now())) {
            throw BusinessException.unprocessable("SLOT_IN_PAST", "Không thể đặt lịch vào thời điểm đã qua");
        }
    }
}
