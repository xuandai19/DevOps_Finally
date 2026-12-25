package com.hospital.appointment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hospital.common.error.BusinessException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AppointmentTest {

    private final Instant start = Instant.now().plus(1, ChronoUnit.DAYS);

    private Appointment newAppointment() {
        return new Appointment(UUID.randomUUID(), UUID.randomUUID(), start, start.plus(30, ChronoUnit.MINUTES),
                "Kham tong quat");
    }

    @Test
    void startsBooked() {
        assertThat(newAppointment().getStatus()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void confirmIsIdempotent() {
        Appointment a = newAppointment();
        assertThat(a.confirm()).isTrue();
        assertThat(a.confirm()).isFalse();
        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
    }

    @Test
    void cancelIsIdempotentAndKeepsReason() {
        Appointment a = newAppointment();
        assertThat(a.cancel("Ban viec")).isTrue();
        assertThat(a.cancel("Ban viec")).isFalse();
        assertThat(a.getCancelReason()).isEqualTo("Ban viec");
    }

    @Test
    void cannotConfirmCancelledAppointment() {
        Appointment a = newAppointment();
        a.cancel(null);
        assertThatThrownBy(a::confirm).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("INVALID_STATE_TRANSITION"));
    }

    @Test
    void cannotCancelCompletedAppointment() {
        Appointment a = newAppointment();
        a.complete();
        assertThatThrownBy(() -> a.cancel("x")).isInstanceOf(BusinessException.class);
    }

    @Test
    void rescheduleMovesSlotAndResetsToBooked() {
        Appointment a = newAppointment();
        a.confirm();
        Instant newStart = start.plus(2, ChronoUnit.HOURS);

        a.reschedule(newStart, newStart.plus(30, ChronoUnit.MINUTES));

        assertThat(a.getSlotStart()).isEqualTo(newStart);
        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void cannotRescheduleCancelledAppointment() {
        Appointment a = newAppointment();
        a.cancel(null);
        assertThatThrownBy(() -> a.reschedule(start.plusSeconds(3600), start.plusSeconds(5400)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void completeIsIdempotent() {
        Appointment a = newAppointment();
        assertThat(a.complete()).isTrue();
        assertThat(a.complete()).isFalse();
    }
}
