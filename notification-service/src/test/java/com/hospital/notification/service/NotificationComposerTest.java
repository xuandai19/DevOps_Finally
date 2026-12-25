package com.hospital.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hospital.common.events.AppointmentEvent;
import com.hospital.common.events.InvoiceEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationComposerTest {

    private final NotificationComposer composer = new NotificationComposer("Asia/Ho_Chi_Minh");
    private final Instant slot = Instant.parse("2026-12-24T02:00:00Z");

    private AppointmentEvent appointmentEvent(String type, Instant previous) {
        return new AppointmentEvent(UUID.randomUUID(), type, Instant.now(), "corr-1", UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), slot, slot.plusSeconds(1800), previous, "BOOKED", null);
    }

    @Test
    void createdMessageShowsClinicLocalTime() {
        NotificationDraft draft = composer.compose(appointmentEvent(AppointmentEvent.CREATED, null));

        // 02:00Z = 09:00 giờ Việt Nam
        assertThat(draft.content()).contains("09:00 ngày 24/12/2026");
        assertThat(draft.correlationId()).isEqualTo("corr-1");
    }

    @Test
    void rescheduledMessageShowsOldAndNewTime() {
        NotificationDraft draft = composer.compose(appointmentEvent(AppointmentEvent.RESCHEDULED,
                Instant.parse("2026-12-23T03:30:00Z")));

        assertThat(draft.title()).isEqualTo("Lịch khám đã thay đổi");
        assertThat(draft.content()).contains("10:30 ngày 23/12/2026").contains("09:00 ngày 24/12/2026");
    }

    @Test
    void unknownAppointmentEventTypeIsRejected() {
        assertThatThrownBy(() -> composer.compose(appointmentEvent("Weird", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invoiceMessagesDifferByType() {
        InvoiceEvent created = new InvoiceEvent(UUID.randomUUID(), InvoiceEvent.CREATED, Instant.now(), null,
                UUID.randomUUID(), "INV-1", UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("200000"), "VND",
                "PENDING");
        InvoiceEvent paid = new InvoiceEvent(created.eventId(), InvoiceEvent.PAID, Instant.now(), null,
                created.invoiceId(), "INV-1", created.examinationId(), created.patientId(), created.amount(), "VND",
                "PAID");

        assertThat(composer.compose(created).title()).isEqualTo("Hóa đơn mới");
        assertThat(composer.compose(paid).title()).isEqualTo("Thanh toán thành công");
        assertThat(composer.compose(paid).content()).contains("INV-1").contains("VND");
    }
}
