package com.hospital.appointment.messaging;

import com.hospital.appointment.config.MessagingConfig;
import com.hospital.appointment.service.AppointmentWriter;
import com.hospital.common.events.ExaminationCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Khi khám xong, đánh dấu lịch hẹn COMPLETED. Lỗi tạm thời sẽ được retry rồi chuyển vào DLQ. */
@Component
public class ExaminationCompletedListener {

    private static final Logger LOG = LoggerFactory.getLogger(ExaminationCompletedListener.class);

    private final AppointmentWriter writer;

    public ExaminationCompletedListener(AppointmentWriter writer) {
        this.writer = writer;
    }

    @RabbitListener(queues = MessagingConfig.EXAMINATION_QUEUE)
    public void onExaminationCompleted(ExaminationCompletedEvent event) {
        LOG.info("event_received type={} appointmentId={}", ExaminationCompletedEvent.TYPE, event.appointmentId());
        writer.markCompleted(event.appointmentId());
    }
}
