package com.hospital.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.notification.domain.Notification;
import com.hospital.notification.repository.NotificationRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationServiceTest {

    private final NotificationRepository repository = mock(NotificationRepository.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final NotificationService service = new NotificationService(repository, meters);

    private final NotificationDraft draft = new NotificationDraft(UUID.randomUUID(), "AppointmentCreated",
            UUID.randomUUID(), "Tieu de", "Noi dung", "corr-1");

    @Test
    void deliversNewEventOnce() {
        assertThat(service.deliver(draft)).isTrue();

        verify(repository).saveAndFlush(any(Notification.class));
        assertThat(meters.counter("hospital.notifications.sent", "type", "AppointmentCreated").count())
                .isEqualTo(1.0);
    }

    @Test
    void ignoresAlreadyProcessedEvent() {
        when(repository.existsByEventId(draft.eventId())).thenReturn(true);

        assertThat(service.deliver(draft)).isFalse();

        verify(repository, never()).saveAndFlush(any());
    }
}
