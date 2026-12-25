package com.hospital.appointment.service;

import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.domain.AppointmentStatus;
import com.hospital.appointment.repository.AppointmentRepository;
import com.hospital.common.correlation.CorrelationIds;
import com.hospital.common.error.BusinessException;
import com.hospital.common.events.AppointmentEvent;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phần ghi dữ liệu (transaction ngắn, KHÔNG gọi HTTP bên trong). Mỗi thay đổi trạng thái ghi kèm
 * một bản ghi outbox trong cùng transaction để thông báo luôn đồng bộ với lịch hẹn.
 */
@Component
public class AppointmentWriter {

    private static final Logger LOG = LoggerFactory.getLogger(AppointmentWriter.class);
    private static final String DOCTOR_SLOT_CONSTRAINT = "excl_appointment_doctor_overlap";
    private static final String PATIENT_SLOT_CONSTRAINT = "excl_appointment_patient_overlap";

    /** Giá trị "không loại trừ lịch nào" khi kiểm tra chồng lấn. */
    private static final UUID NO_APPOINTMENT = new UUID(0L, 0L);

    private final AppointmentRepository repository;
    private final OutboxService outbox;
    private final MeterRegistry meters;

    public AppointmentWriter(AppointmentRepository repository, OutboxService outbox, MeterRegistry meters) {
        this.repository = repository;
        this.outbox = outbox;
        this.meters = meters;
    }

    @Transactional
    public Appointment create(UUID patientId, UUID doctorId, Instant start, Instant end, String reason) {
        // Lớp 1: kiểm tra xung đột (thông báo lỗi rõ ràng, không tốn lần ghi thất bại).
        lockSchedules(patientId, doctorId);
        assertSlotFree(patientId, doctorId, start, end, NO_APPOINTMENT);
        Appointment appointment = new Appointment(patientId, doctorId, start, end, reason);
        // Lớp 2: exclusion constraint [start, end) ở CSDL — chặn cả đường ghi không đi qua khóa trên.
        saveAndTranslateConflict(appointment);
        publish(appointment, AppointmentEvent.CREATED, Topology.APPOINTMENT_CREATED, null, null);
        meters.counter("hospital.appointments.created").increment();
        LOG.info("appointment_created appointmentId={} doctorId={} slotStart={}", appointment.getId(), doctorId,
                start);
        return appointment;
    }

    @Transactional
    public Appointment reschedule(UUID id, Instant newStart, Instant newEnd) {
        Appointment appointment = load(id);
        Instant previousStart = appointment.getSlotStart();
        if (previousStart.equals(newStart)) {
            throw BusinessException.badRequest("SLOT_UNCHANGED", "Khung giờ mới trùng khung giờ hiện tại");
        }
        lockSchedules(appointment.getPatientId(), appointment.getDoctorId());
        assertSlotFree(appointment.getPatientId(), appointment.getDoctorId(), newStart, newEnd, id);
        appointment.reschedule(newStart, newEnd);
        saveAndTranslateConflict(appointment);
        publish(appointment, AppointmentEvent.RESCHEDULED, Topology.APPOINTMENT_RESCHEDULED, previousStart, null);
        meters.counter("hospital.appointments.rescheduled").increment();
        LOG.info("appointment_rescheduled appointmentId={} from={} to={}", id, previousStart, newStart);
        return appointment;
    }

    @Transactional
    public Appointment confirm(UUID id) {
        Appointment appointment = load(id);
        if (appointment.confirm()) {
            repository.saveAndFlush(appointment);
            publish(appointment, AppointmentEvent.CONFIRMED, Topology.APPOINTMENT_CONFIRMED, null, null);
            LOG.info("appointment_confirmed appointmentId={}", id);
        }
        return appointment;
    }

    @Transactional
    public Appointment cancel(UUID id, String reason) {
        Appointment appointment = load(id);
        if (appointment.cancel(reason)) {
            repository.saveAndFlush(appointment);
            publish(appointment, AppointmentEvent.CANCELLED, Topology.APPOINTMENT_CANCELLED, null, reason);
            meters.counter("hospital.appointments.cancelled").increment();
            LOG.info("appointment_cancelled appointmentId={}", id);
        }
        return appointment;
    }

    /** Được gọi khi nhận sự kiện examination.completed; idempotent theo trạng thái. */
    @Transactional
    public void markCompleted(UUID appointmentId) {
        Appointment appointment = repository.findById(appointmentId).orElse(null);
        if (appointment == null) {
            LOG.warn("complete_ignored_appointment_missing appointmentId={}", appointmentId);
            return;
        }
        if (appointment.getStatus() == AppointmentStatus.CANCELLED) {
            LOG.warn("complete_ignored_appointment_cancelled appointmentId={}", appointmentId);
            return;
        }
        if (appointment.complete()) {
            repository.saveAndFlush(appointment);
            LOG.info("appointment_completed appointmentId={}", appointmentId);
        }
    }

    /** Luôn khóa bác sĩ trước, bệnh nhân sau để không tạo vòng deadlock. */
    private void lockSchedules(UUID patientId, UUID doctorId) {
        repository.lockSchedule("doctor:" + doctorId);
        repository.lockSchedule("patient:" + patientId);
    }

    private void assertSlotFree(UUID patientId, UUID doctorId, Instant start, Instant end, UUID excludeId) {
        if (repository.existsDoctorOverlap(doctorId, start, end, AppointmentStatus.ACTIVE, excludeId)) {
            throw slotTaken();
        }
        if (repository.existsPatientOverlap(patientId, start, end, AppointmentStatus.ACTIVE, excludeId)) {
            throw patientBusy();
        }
    }

    private void saveAndTranslateConflict(Appointment appointment) {
        try {
            repository.saveAndFlush(appointment);
        } catch (DataIntegrityViolationException ex) {
            String detail = String.valueOf(ex.getMostSpecificCause().getMessage());
            if (detail.contains(DOCTOR_SLOT_CONSTRAINT)) {
                throw slotTaken();
            }
            if (detail.contains(PATIENT_SLOT_CONSTRAINT)) {
                throw patientBusy();
            }
            throw ex;
        }
    }

    private BusinessException slotTaken() {
        meters.counter("hospital.appointments.conflicts", "type", "doctor_slot").increment();
        return BusinessException.conflict("SLOT_ALREADY_BOOKED", "Khung giờ này của bác sĩ đã có người đặt");
    }

    private BusinessException patientBusy() {
        meters.counter("hospital.appointments.conflicts", "type", "patient_slot").increment();
        return BusinessException.conflict("PATIENT_SLOT_CONFLICT", "Bệnh nhân đã có lịch khám khác vào khung giờ này");
    }

    private Appointment load(UUID id) {
        return repository.findById(id).orElseThrow(() -> BusinessException.notFound("APPOINTMENT_NOT_FOUND",
                "Không tìm thấy lịch hẹn " + id));
    }

    private void publish(Appointment a, String eventType, String routingKey, Instant previousStart, String reason) {
        UUID eventId = UUID.randomUUID();
        AppointmentEvent event = new AppointmentEvent(eventId, eventType, Instant.now(), CorrelationIds.current(),
                a.getId(), a.getPatientId(), a.getDoctorId(), a.getSlotStart(), a.getSlotEnd(), previousStart,
                a.getStatus().name(), reason);
        outbox.append(eventId, routingKey, eventType, a.getId().toString(), event);
    }
}
