package com.hospital.appointment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.domain.AppointmentStatus;
import com.hospital.appointment.repository.AppointmentRepository;
import com.hospital.common.error.BusinessException;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class AppointmentWriterTest {

    private AppointmentRepository repository;
    private OutboxService outbox;
    private SimpleMeterRegistry meters;
    private AppointmentWriter writer;

    private final UUID patientId = UUID.randomUUID();
    private final UUID doctorId = UUID.randomUUID();
    private final Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
    private final Instant end = start.plus(30, ChronoUnit.MINUTES);

    @BeforeEach
    void setUp() {
        repository = mock(AppointmentRepository.class);
        outbox = mock(OutboxService.class);
        meters = new SimpleMeterRegistry();
        writer = new AppointmentWriter(repository, outbox, meters);
    }

    @Test
    void createSavesAndWritesOutboxEvent() {
        Appointment created = writer.create(patientId, doctorId, start, end, "Dau dau");

        assertThat(created.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        verify(repository).saveAndFlush(created);
        verify(outbox).append(any(UUID.class), eq(Topology.APPOINTMENT_CREATED), eq("AppointmentCreated"),
                eq(created.getId().toString()), any());
        assertThat(meters.counter("hospital.appointments.created").count()).isEqualTo(1.0);
    }

    @Test
    void createRejectsWhenDoctorSlotAlreadyTaken() {
        when(repository.existsDoctorOverlap(eq(doctorId), eq(start), eq(end), eq(AppointmentStatus.ACTIVE), any()))
                .thenReturn(true);

        assertThatThrownBy(() -> writer.create(patientId, doctorId, start, end, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SLOT_ALREADY_BOOKED"));
        verify(repository, never()).saveAndFlush(any());
        verify(outbox, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void createRejectsWhenPatientAlreadyBusy() {
        when(repository.existsPatientOverlap(eq(patientId), eq(start), eq(end), eq(AppointmentStatus.ACTIVE), any()))
                .thenReturn(true);

        assertThatThrownBy(() -> writer.create(patientId, doctorId, start, end, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PATIENT_SLOT_CONFLICT"));
    }

    @Test
    void exclusionViolationFromRaceIsTranslatedTo409() {
        // Hai request cùng vượt qua bước kiểm tra; exclusion constraint ở CSDL từ chối request thứ hai.
        when(repository.saveAndFlush(any(Appointment.class))).thenThrow(new DataIntegrityViolationException(
                "conflicting key value violates exclusion constraint \"excl_appointment_doctor_overlap\""));

        assertThatThrownBy(() -> writer.create(patientId, doctorId, start, end, null))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("SLOT_ALREADY_BOOKED");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
        verify(outbox, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void cancelTwiceOnlyPublishesOneEvent() {
        Appointment existing = new Appointment(patientId, doctorId, start, end, null);
        when(repository.findById(existing.getId())).thenReturn(java.util.Optional.of(existing));

        writer.cancel(existing.getId(), "Ban viec");
        writer.cancel(existing.getId(), "Ban viec");

        verify(outbox).append(any(UUID.class), eq(Topology.APPOINTMENT_CANCELLED), any(), any(), any());
    }

    @Test
    void markCompletedIgnoresCancelledAppointment() {
        Appointment existing = new Appointment(patientId, doctorId, start, end, null);
        existing.cancel(null);
        when(repository.findById(existing.getId())).thenReturn(java.util.Optional.of(existing));

        writer.markCompleted(existing.getId());

        assertThat(existing.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
    }

    @Test
    void rejectsPartiallyOverlappingRangeButAllowsAdjacentOne() {
        Instant eight = Instant.parse("2027-01-04T01:00:00Z"); // 08:00 Asia/Ho_Chi_Minh
        Appointment booked = new Appointment(patientId, doctorId, eight, eight.plus(1, ChronoUnit.HOURS), null);
        // Mock trả lời theo đúng quy tắc [start, end) của Appointment; câu JPQL thật được kiểm ở AppointmentFlowIT.
        when(repository.existsDoctorOverlap(eq(doctorId), any(), any(), any(), any()))
                .thenAnswer(inv -> booked.overlaps(inv.getArgument(1), inv.getArgument(2)));

        Instant halfPast = eight.plus(30, ChronoUnit.MINUTES);
        assertThatThrownBy(() -> writer.create(UUID.randomUUID(), doctorId, halfPast,
                eight.plus(1, ChronoUnit.HOURS), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SLOT_ALREADY_BOOKED"));

        Instant nine = eight.plus(1, ChronoUnit.HOURS);
        assertThat(writer.create(UUID.randomUUID(), doctorId, nine, nine.plus(1, ChronoUnit.HOURS), null)
                .getSlotStart()).isEqualTo(nine);
    }

    @Test
    void confirmAndRescheduleUpdateStateAndPublish() {
        Appointment existing = new Appointment(patientId, doctorId, start, end, null);
        when(repository.findById(existing.getId())).thenReturn(java.util.Optional.of(existing));

        writer.confirm(existing.getId());
        writer.reschedule(existing.getId(), end, end.plus(30, ChronoUnit.MINUTES));

        assertThat(existing.getSlotStart()).isEqualTo(end);
        assertThat(existing.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        verify(outbox).append(any(UUID.class), eq(Topology.APPOINTMENT_CONFIRMED), any(), any(), any());
        verify(outbox).append(any(UUID.class), eq(Topology.APPOINTMENT_RESCHEDULED), any(), any(), any());
        // Lịch đang đổi phải được loại khỏi phép kiểm tra chồng lấn với chính nó.
        verify(repository).existsDoctorOverlap(eq(doctorId), eq(end), any(), any(), eq(existing.getId()));
    }
}
