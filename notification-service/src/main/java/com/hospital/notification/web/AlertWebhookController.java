package com.hospital.notification.web;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hospital.common.error.BusinessException;
import com.hospital.common.security.Hmac;
import com.hospital.common.security.Secrets;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nhận webhook của Alertmanager (mạng Docker nội bộ, không route qua gateway) và ghi log cảnh báo.
 * Yêu cầu "Authorization: Bearer ALERT_WEBHOOK_SECRET"; giới hạn kích thước và số alert; chỉ giá trị trong
 * allowlist mới thành metric tag để cardinality không thể bùng nổ.
 */
@RestController
@RequestMapping("/internal/alertmanager")
public class AlertWebhookController {

    static final int MAX_BODY_BYTES = 64 * 1024;
    static final int MAX_ALERTS = 50;
    private static final Logger LOG = LoggerFactory.getLogger(AlertWebhookController.class);
    private static final String OTHER = "other";
    // Đồng bộ với observability/prometheus/rules/alerts.yml.
    private static final Set<String> ALERT_NAMES = Set.of("ServiceDown", "RabbitMQDown", "HighErrorRate",
            "HighLatencyP95", "DeadLetterQueueNotEmpty", "OutboxPublishFailing", "JvmHeapUsageHigh",
            "HostMemoryLow", "HostDiskAlmostFull");
    private static final Set<String> SEVERITIES = Set.of("critical", "warning", "info");
    private static final Set<String> SERVICES = Set.of("api-gateway", "patient-service", "doctor-service",
            "appointment-service", "examination-service", "billing-service", "notification-service");
    private static final Set<String> STATUSES = Set.of("firing", "resolved");

    private final MeterRegistry meters;
    private final ObjectMapper mapper;
    private final String expectedAuthorization;

    public AlertWebhookController(MeterRegistry meters, ObjectMapper mapper,
                                  @Value("${app.alerts.webhook-secret}") String secret) {
        this.meters = meters;
        this.mapper = mapper;
        this.expectedAuthorization = Secrets.isMissingOrPlaceholder(secret) ? null : "Bearer " + secret;
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> receive(HttpServletRequest request) throws IOException {
        // Xác thực TRƯỚC khi đọc body.
        if (expectedAuthorization == null) {
            throw BusinessException.unavailable("WEBHOOK_MISCONFIGURED", "Webhook chưa được cấu hình secret");
        }
        if (!Hmac.matches(expectedAuthorization, request.getHeader(HttpHeaders.AUTHORIZATION))) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Sai secret webhook");
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw tooLarge();
        }
        AlertmanagerPayload payload;
        try {
            payload = mapper.readValue(body, AlertmanagerPayload.class);
        } catch (IOException ex) {
            throw BusinessException.badRequest("WEBHOOK_PAYLOAD_INVALID", "Payload không hợp lệ");
        }
        List<Alert> alerts = payload == null || payload.alerts() == null ? List.of() : payload.alerts();
        if (alerts.size() > MAX_ALERTS) {
            throw tooLarge();
        }
        for (Alert alert : alerts) {
            if (alert != null) {
                record(alert);
            }
        }
        return ResponseEntity.noContent().build();
    }

    private void record(Alert alert) {
        Map<String, String> labels = alert.labels() == null ? Map.of() : alert.labels();
        String status = allow(STATUSES, alert.status());
        String name = allow(ALERT_NAMES, labels.get("alertname"));
        String severity = allow(SEVERITIES, labels.get("severity"));
        String service = allow(SERVICES, labels.get("service"));
        LOG.warn("alert_received status={} alertname={} severity={} service={}", status, name, severity, service);
        meters.counter("hospital.alerts.received", "status", status, "alertname", name, "severity", severity,
                "service", service).increment();
    }

    private static String allow(Set<String> allowed, String value) {
        return value != null && allowed.contains(value) ? value : OTHER;
    }

    private static BusinessException tooLarge() {
        return new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE",
                "Payload hoặc số alert vượt giới hạn");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlertmanagerPayload(String status, List<Alert> alerts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Alert(String status, Map<String, String> labels) {
    }
}
