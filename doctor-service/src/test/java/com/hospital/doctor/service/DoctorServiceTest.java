package com.hospital.doctor.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.common.error.BusinessException;
import com.hospital.doctor.domain.Doctor;
import com.hospital.doctor.domain.WorkSchedule;
import com.hospital.doctor.dto.DoctorRequest;
import com.hospital.doctor.dto.ScheduleRequest;
import com.hospital.doctor.dto.SlotResponse;
import com.hospital.doctor.repository.DoctorRepository;
import com.hospital.doctor.repository.WorkScheduleRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

class DoctorServiceTest {

    private DoctorRepository doctors;
    private WorkScheduleRepository schedules;
    private DoctorService service;
    private Doctor doctor;

    @BeforeEach
    void setUp() {
        doctors = mock(DoctorRepository.class);
        schedules = mock(WorkScheduleRepository.class);
        service = new DoctorService(doctors, schedules, "Asia/Ho_Chi_Minh");
        doctor = new Doctor("BS000001", "Bs. A", "Noi", null, null, new BigDecimal("200000"));
        when(doctors.findById(doctor.getId())).thenReturn(Optional.of(doctor));
        when(doctors.findByIdForUpdate(doctor.getId())).thenReturn(Optional.of(doctor));
    }

    @Test
    void rejectsOverlappingSchedule() {
        WorkSchedule existing = new WorkSchedule(doctor.getId(), 1, LocalTime.of(8, 0), LocalTime.of(11, 0), 30);
        when(schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctor.getId())).thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.addSchedule(doctor.getId(),
                new ScheduleRequest(1, LocalTime.of(10, 0), LocalTime.of(12, 0), 30)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SCHEDULE_OVERLAP"));
        verify(schedules, never()).save(any());
    }

    @Test
    void allowsAdjacentScheduleOnSameDay() {
        WorkSchedule existing = new WorkSchedule(doctor.getId(), 1, LocalTime.of(8, 0), LocalTime.of(11, 0), 30);
        when(schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctor.getId())).thenReturn(List.of(existing));

        service.addSchedule(doctor.getId(), new ScheduleRequest(1, LocalTime.of(11, 0), LocalTime.of(12, 0), 30));

        verify(schedules).save(any(WorkSchedule.class));
    }

    @Test
    void rejectsInvertedTimeRange() {
        assertThatThrownBy(() -> service.addSchedule(doctor.getId(),
                new ScheduleRequest(1, LocalTime.of(12, 0), LocalTime.of(8, 0), 30)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SCHEDULE_INVALID_RANGE"));
    }

    @Test
    void workingSlotsFollowWeeklySchedule() {
        WorkSchedule monday = new WorkSchedule(doctor.getId(), 1, LocalTime.of(8, 0), LocalTime.of(9, 0), 30);
        when(schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctor.getId())).thenReturn(List.of(monday));

        List<SlotResponse> slots = service.workingSlots(doctor.getId(), LocalDate.of(2026, 12, 21));

        assertThat(slots).hasSize(2);
        assertThat(service.workingSlots(doctor.getId(), LocalDate.of(2026, 12, 22))).isEmpty();
    }

    @Test
    void rejectsPartialOverlapOfHalfOpenRanges() {
        WorkSchedule existing = new WorkSchedule(doctor.getId(), 1, LocalTime.of(8, 0), LocalTime.of(9, 0), 30);
        when(schedules.findByDoctorIdOrderByDayOfWeekAscStartTimeAsc(doctor.getId())).thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.addSchedule(doctor.getId(),
                new ScheduleRequest(1, LocalTime.of(8, 30), LocalTime.of(9, 0), 30)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SCHEDULE_OVERLAP"));
        verify(schedules, never()).save(any());
    }

    @Test
    void createGetAndListDoctors() {
        when(doctors.nextCodeValue()).thenReturn(5L);
        when(doctors.findByActiveTrue(any())).thenReturn(new PageImpl<>(List.of(doctor)));

        assertThat(service.create(new DoctorRequest("Bs. B", "Noi", null, null, BigDecimal.ONE)).doctorCode())
                .isEqualTo("BS000005");
        assertThat(service.get(doctor.getId()).fullName()).isEqualTo("Bs. A");
        assertThat(service.list(null, 0, 20).content()).hasSize(1);
        assertThat(service.listSchedules(doctor.getId())).isEmpty();
    }
}
