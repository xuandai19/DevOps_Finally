package com.hospital.examination.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.common.error.BusinessException;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.Role;
import com.hospital.examination.client.AppointmentClient;
import com.hospital.examination.client.AppointmentClient.AppointmentView;
import com.hospital.examination.domain.Examination;
import com.hospital.examination.dto.CreateExaminationRequest;
import com.hospital.examination.dto.ExaminationResponse;
import com.hospital.examination.repository.ExaminationRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;

class ExaminationServiceTest {

    private AppointmentClient appointments;
    private ExaminationWriter writer;
    private ExaminationService service;

    private static final CurrentUser ADMIN = new CurrentUser(UUID.randomUUID(), Role.ADMIN);

    private final UUID appointmentId = UUID.randomUUID();
    private final UUID patientId = UUID.randomUUID();
    private final UUID doctorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        appointments = mock(AppointmentClient.class);
        writer = mock(ExaminationWriter.class);
        service = new ExaminationService(appointments, writer, mock(ExaminationRepository.class),
                new BigDecimal("200000"), "VND");
    }

    private CreateExaminationRequest request(BigDecimal fee) {
        return new CreateExaminationRequest(appointmentId, "Ho, sot", "Cam cum gia lap", "Nghi ngoi", fee);
    }

    @Test
    void usesPatientAndDoctorFromAppointmentAndDefaultFee() {
        when(appointments.get(appointmentId)).thenReturn(new AppointmentView(appointmentId, patientId, doctorId,
                "CONFIRMED"));
        when(writer.save(any(Examination.class))).thenAnswer(inv -> inv.getArgument(0));

        ExaminationResponse response = service.record(request(null), ADMIN);

        ArgumentCaptor<Examination> captor = forClass(Examination.class);
        verify(writer).save(captor.capture());
        assertThat(captor.getValue().getPatientId()).isEqualTo(patientId);
        assertThat(captor.getValue().getDoctorId()).isEqualTo(doctorId);
        assertThat(response.serviceFee()).isEqualByComparingTo("200000");
        assertThat(response.currency()).isEqualTo("VND");
    }

    @Test
    void keepsExplicitFee() {
        when(appointments.get(appointmentId)).thenReturn(new AppointmentView(appointmentId, patientId, doctorId,
                "BOOKED"));
        when(writer.save(any(Examination.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.record(request(new BigDecimal("350000")), ADMIN).serviceFee()).isEqualByComparingTo("350000");
    }

    @Test
    void rejectsCancelledAppointment() {
        when(appointments.get(appointmentId)).thenReturn(new AppointmentView(appointmentId, patientId, doctorId,
                "CANCELLED"));

        assertThatThrownBy(() -> service.record(request(null), ADMIN))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("APPOINTMENT_NOT_EXAMINABLE"));
        verify(writer, never()).save(any());
    }

    @Test
    void rejectsAlreadyCompletedAppointment() {
        when(appointments.get(appointmentId)).thenReturn(new AppointmentView(appointmentId, patientId, doctorId,
                "COMPLETED"));

        assertThatThrownBy(() -> service.record(request(null), ADMIN)).isInstanceOf(BusinessException.class);
    }

    @Test
    void doctorCannotRecordExaminationForAnotherDoctorsAppointment() {
        when(appointments.get(appointmentId)).thenReturn(new AppointmentView(appointmentId, patientId, doctorId,
                "CONFIRMED"));

        assertThatThrownBy(() -> service.record(request(null), new CurrentUser(UUID.randomUUID(), Role.DOCTOR)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("ACCESS_DENIED"));
        verify(writer, never()).save(any());
    }

    @Test
    void getAndListMapStoredExaminations() {
        ExaminationRepository repository = mock(ExaminationRepository.class);
        ExaminationService reading = new ExaminationService(appointments, writer, repository,
                new BigDecimal("200000"), "VND");
        Examination stored = new Examination(appointmentId, patientId, doctorId, null, "Gia lap", null,
                BigDecimal.TEN, "VND");
        when(repository.findById(stored.getId())).thenReturn(Optional.of(stored));
        when(repository.findByPatientId(eq(patientId), any())).thenReturn(new PageImpl<>(List.of(stored)));
        when(repository.findByPatientIdAndDoctorId(eq(patientId), eq(doctorId), any()))
                .thenReturn(new PageImpl<>(List.of(stored)));

        assertThat(reading.get(stored.getId()).patientId()).isEqualTo(patientId);
        assertThat(reading.listByPatient(patientId, 0, 20).content()).hasSize(1);
        assertThat(reading.listByPatientAndDoctor(patientId, doctorId, 0, 20).content()).hasSize(1);
    }
}
