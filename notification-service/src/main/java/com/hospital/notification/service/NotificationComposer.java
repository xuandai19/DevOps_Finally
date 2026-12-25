package com.hospital.notification.service;

import com.hospital.common.events.AppointmentEvent;
import com.hospital.common.events.ExaminationCompletedEvent;
import com.hospital.common.events.InvoiceEvent;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Soạn nội dung thông báo tiếng Việt từ sự kiện nghiệp vụ. Không đưa dữ liệu y tế nhạy cảm vào nội dung. */
@Component
public class NotificationComposer {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");

    private final ZoneId clinicZone;

    public NotificationComposer(@Value("${app.clinic-zone}") String clinicZone) {
        this.clinicZone = ZoneId.of(clinicZone);
    }

    public NotificationDraft compose(AppointmentEvent e) {
        String when = format(e.slotStart());
        String ref = shortId(e.appointmentId().toString());
        String title;
        String content;
        switch (e.eventType()) {
            case AppointmentEvent.CREATED -> {
                title = "Đặt lịch khám thành công";
                content = "Lịch khám " + ref + " đã được đặt vào " + when + ". Vui lòng chờ xác nhận.";
            }
            case AppointmentEvent.CONFIRMED -> {
                title = "Lịch khám đã được xác nhận";
                content = "Lịch khám " + ref + " vào " + when + " đã được xác nhận.";
            }
            case AppointmentEvent.RESCHEDULED -> {
                title = "Lịch khám đã thay đổi";
                content = "Lịch khám " + ref + " đã đổi từ " + format(e.previousSlotStart()) + " sang " + when + ".";
            }
            case AppointmentEvent.CANCELLED -> {
                title = "Lịch khám đã bị hủy";
                content = "Lịch khám " + ref + " vào " + when + " đã được hủy.";
            }
            default -> throw new IllegalArgumentException("Loại sự kiện lịch khám không hỗ trợ: " + e.eventType());
        }
        return new NotificationDraft(e.eventId(), e.eventType(), e.patientId(), title, content, e.correlationId());
    }

    public NotificationDraft compose(ExaminationCompletedEvent e) {
        return new NotificationDraft(e.eventId(), ExaminationCompletedEvent.TYPE, e.patientId(),
                "Đã có kết quả khám",
                "Kết quả khám mô phỏng của lịch " + shortId(e.appointmentId().toString())
                        + " đã sẵn sàng. Hóa đơn sẽ được gửi sau ít phút.", e.correlationId());
    }

    public NotificationDraft compose(InvoiceEvent e) {
        String amount = NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(e.amount());
        String title;
        String content;
        if (InvoiceEvent.PAID.equals(e.eventType())) {
            title = "Thanh toán thành công";
            content = "Hóa đơn " + e.invoiceNo() + " số tiền " + amount + " " + e.currency() + " đã thanh toán.";
        } else {
            title = "Hóa đơn mới";
            content = "Hóa đơn " + e.invoiceNo() + " số tiền " + amount + " " + e.currency()
                    + " đã được tạo, vui lòng thanh toán.";
        }
        return new NotificationDraft(e.eventId(), e.eventType(), e.patientId(), title, content, e.correlationId());
    }

    private String format(Instant instant) {
        return instant == null ? "(không rõ)" : TIME_FORMAT.format(instant.atZone(clinicZone));
    }

    private static String shortId(String id) {
        return "#" + id.substring(0, 8);
    }
}
