package com.hospital.notification.service;

import com.hospital.common.dto.PageResponse;
import com.hospital.notification.domain.Notification;
import com.hospital.notification.dto.NotificationResponse;
import com.hospital.notification.repository.NotificationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository repository;
    private final MeterRegistry meters;

    public NotificationService(NotificationRepository repository, MeterRegistry meters) {
        this.repository = repository;
        this.meters = meters;
    }

    /**
     * Lưu và "gửi" thông báo. Idempotent theo eventId: trả về false nếu sự kiện đã xử lý trước đó.
     * Vi phạm unique (hai bản sao xử lý song song) ném DataIntegrityViolationException để listener bỏ qua.
     */
    @Transactional
    public boolean deliver(NotificationDraft draft) {
        if (repository.existsByEventId(draft.eventId())) {
            LOG.info("notification_duplicate_ignored eventId={} type={}", draft.eventId(), draft.eventType());
            return false;
        }
        repository.saveAndFlush(new Notification(draft.eventId(), draft.eventType(), draft.patientId(),
                draft.title(), draft.content(), draft.correlationId()));
        meters.counter("hospital.notifications.sent", "type", draft.eventType()).increment();
        LOG.info("notification_sent eventId={} type={} patientId={}", draft.eventId(), draft.eventType(),
                draft.patientId());
        return true;
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> listByPatient(UUID patientId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.of(repository.findByPatientId(patientId, pageRequest), NotificationResponse::from);
    }
}
