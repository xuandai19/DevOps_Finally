package com.hospital.appointment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.appointment.client.DoctorClient;
import com.hospital.appointment.client.PatientClient;
import com.hospital.appointment.domain.Appointment;
import com.hospital.appointment.dto.AppointmentResponse;
import com.hospital.appointment.dto.CreateAppointmentRequest;
import com.hospital.appointment.dto.SlotView;
import com.hospital.appointment.repository.AppointmentRepository;
import com.hospital.common.error.BusinessException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AppointmentServiceTest {

    private PatientClient patients;
    private DoctorClient doctors;
    private AppointmentWriter writer;
    private AppointmentRepository repository;
    private AppointmentService service;

    private final UUID patientId = UUID.randomUUID();
    private final UUID doctorId = UUID.randomUUID();
    private final Instant start = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
    private final Instant end = start.plus(30, ChronoUnit.MINUTES);

    @BeforeEach
    void setUp() {
        patients = mock(PatientClient.class);
        doctors = mock(DoctorClient.class);
        writer = mock(AppointmentWriter.class);
        repository = mock(AppointmentRepository.class);
        service = new AppointmentService(patients, doctors, writer, repository, "Asia/Ho_Chi_Minh");
    }

    @Test
    void createValidatesRemotesThenPersistsUsingDoctorSlotBoundaries() {
        when(doctors.findWorkingSlot(doctorId, start)).thenReturn(Optional.of(new SlotView(start, end)));
        Appointment saved = new Appointment(patientId, doctorId, start, end, "Dau dau");
        when(writer.create(patientId, doctorId, start, end, "Dau dau")).thenReturn(saved);

        AppointmentResponse response = service.create(new CreateAppointmentRequest(patientId, doctorId, start,
                "Dau dau"));

        assertThat(response.slotEnd()).isEqualTo(end);
        verify(patients).requireExists(patientId);
        verify(doctors).requireActiveDoctor(doctorId);
    }

    @Test
    void createRejectsPastSlotWithoutCallingOtherServices() {
        Instant past = Instant.now().minus(1, ChronoUnit.HOURS);

        assertThatThrownBy(() -> service.create(new CreateAppointmentRequest(patientId, doctorId, past, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SLOT_IN_PAST"));
        verify(patients, never()).requireExists(any());
    }

    @Test
    void createRejectsSlotOutsideWorkingHours() {
        when(doctors.findWorkingSlot(doctorId, start)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateAppointmentRequest(patientId, doctorId, start, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SLOT_NOT_AVAILABLE"));
        verify(writer, never()).create(any(), any(), any(), any(), any());
    }

    @Test
    void availableSlotsExcludeBookedAndPastSlots() {
        Instant past = Instant.now().minus(3, ChronoUnit.HOURS);
        SlotView pastSlot = new SlotView(past, past.plus(30, ChronoUnit.MINUTES));
        SlotView bookedSlot = new SlotView(start, end);
        SlotView freeSlot = new SlotView(end, end.plus(30, ChronoUnit.MINUTES));
        java.time.LocalDate date = start.atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
        when(doctors.workingSlots(doctorId, date)).thenReturn(List.of(pastSlot, bookedSlot, freeSlot));
        when(repository.findActiveInRange(eq(doctorId), any(), any(), any()))
                .thenReturn(List.of(new Appointment(patientId, doctorId, start, end, null)));

        List<SlotView> available = service.availableSlots(doctorId, date);

        assertThat(available).containsExactly(freeSlot);
    }
}
