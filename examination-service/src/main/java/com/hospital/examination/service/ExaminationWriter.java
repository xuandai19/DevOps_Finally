package com.hospital.examination.service;

import com.hospital.common.correlation.CorrelationIds;
import com.hospital.common.error.BusinessException;
import com.hospital.common.events.ExaminationCompletedEvent;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxService;
import com.hospital.examination.domain.Examination;
import com.hospital.examination.repository.ExaminationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Lưu kết quả khám và sự kiện examination.completed trong cùng một transaction (outbox). */
@Component
public class ExaminationWriter {

    private static final Logger LOG = LoggerFactory.getLogger(ExaminationWriter.class);

    private final ExaminationRepository repository;
    private final OutboxService outbox;
    private final MeterRegistry meters;

    public ExaminationWriter(ExaminationRepository repository, OutboxService outbox, MeterRegistry meters) {
        this.repository = repository;
        this.outbox = outbox;
        this.meters = meters;
    }

    @Transactional
    public Examination save(Examination examination) {
        if (repository.existsByAppointmentId(examination.getAppointmentId())) {
            throw alreadyRecorded();
        }
        try {
            repository.saveAndFlush(examination);
        } catch (DataIntegrityViolationException ex) {
            throw alreadyRecorded();
        }
        UUID eventId = UUID.randomUUID();
        ExaminationCompletedEvent event = new ExaminationCompletedEvent(eventId, Instant.now(),
                CorrelationIds.current(), examination.getId(), examination.getAppointmentId(),
                examination.getPatientId(), examination.getDoctorId(), examination.getServiceFee(),
                examination.getCurrency());
        outbox.append(eventId, Topology.EXAMINATION_COMPLETED, ExaminationCompletedEvent.TYPE,
                examination.getId().toString(), event);
        meters.counter("hospital.examinations.completed").increment();
        LOG.info("examination_completed examinationId={} appointmentId={}", examination.getId(),
                examination.getAppointmentId());
        return examination;
    }

    private static BusinessException alreadyRecorded() {
        return BusinessException.conflict("EXAMINATION_ALREADY_RECORDED",
                "Lịch hẹn này đã có kết quả khám");
    }
}
