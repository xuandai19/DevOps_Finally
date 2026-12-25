package com.hospital.patient.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.common.error.BusinessException;
import com.hospital.patient.domain.Gender;
import com.hospital.patient.domain.Patient;
import com.hospital.patient.dto.PatientRequest;
import com.hospital.patient.dto.PatientResponse;
import com.hospital.patient.repository.PatientRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class PatientServiceTest {

    @Mock
    private PatientRepository repository;

    @InjectMocks
    private PatientService service;

    private final PatientRequest request = new PatientRequest("Nguyen Van A", LocalDate.of(1990, 1, 1),
            Gender.MALE, "0911111111", "a@example.test", "Dia chi gia lap");

    @Test
    void createGeneratesPatientCodeAndSaves() {
        when(repository.existsByPhone("0911111111")).thenReturn(false);
        when(repository.nextCodeValue()).thenReturn(1234L);

        PatientResponse response = service.create(request);

        assertThat(response.patientCode()).isEqualTo("BN00001234");
        assertThat(response.fullName()).isEqualTo("Nguyen Van A");
        verify(repository).saveAndFlush(any(Patient.class));
    }

    @Test
    void createRejectsDuplicatePhone() {
        when(repository.existsByPhone("0911111111")).thenReturn(true);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PATIENT_PHONE_EXISTS"));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void getThrowsNotFoundForUnknownPatient() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PATIENT_NOT_FOUND"));
    }

    @Test
    void listListOwnAndUpdate() {
        Patient patient = new Patient("BN1", "Nguyen Van A", LocalDate.of(1990, 1, 1), Gender.MALE,
                "0911111111", null, null);
        when(repository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(patient)));
        when(repository.findById(patient.getId())).thenReturn(Optional.of(patient));

        assertThat(service.list(null, 0, 20).content()).hasSize(1);
        assertThat(service.listOwn(patient.getId(), 0, 20).totalElements()).isEqualTo(1);
        assertThat(service.listOwn(patient.getId(), 1, 20).content()).isEmpty();
        assertThat(service.update(patient.getId(), request).fullName()).isEqualTo("Nguyen Van A");
    }
}
