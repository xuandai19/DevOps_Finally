package com.hospital.billing.messaging;

import com.hospital.billing.config.MessagingConfig;
import com.hospital.billing.service.InvoiceService;
import com.hospital.common.events.ExaminationCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/** Khám xong → tự tạo hóa đơn. Lỗi tạm thời được retry rồi chuyển vào DLQ. */
@Component
public class ExaminationCompletedListener {

    private static final Logger LOG = LoggerFactory.getLogger(ExaminationCompletedListener.class);

    private final InvoiceService service;

    public ExaminationCompletedListener(InvoiceService service) {
        this.service = service;
    }

    @RabbitListener(queues = MessagingConfig.EXAMINATION_QUEUE)
    public void onExaminationCompleted(ExaminationCompletedEvent event) {
        LOG.info("event_received type={} examinationId={}", ExaminationCompletedEvent.TYPE, event.examinationId());
        try {
            service.createFromExamination(event);
        } catch (DataIntegrityViolationException duplicate) {
            // Chỉ nuốt đúng lỗi trùng examination_id; lỗi ràng buộc khác (vd. amount <= 0) phải vào DLQ.
            if (!String.valueOf(duplicate.getMostSpecificCause().getMessage()).contains("uq_invoice_examination")) {
                throw duplicate;
            }
            // Bản sao sự kiện xử lý song song đã tạo hóa đơn trước: coi như thành công.
            LOG.info("invoice_duplicate_ignored examinationId={}", event.examinationId());
        }
    }
}
