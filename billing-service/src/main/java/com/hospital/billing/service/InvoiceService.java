package com.hospital.billing.service;

import com.hospital.billing.domain.Invoice;
import com.hospital.billing.domain.InvoiceStatus;
import com.hospital.billing.domain.PaymentMethod;
import com.hospital.billing.dto.CreateInvoiceRequest;
import com.hospital.billing.dto.InvoiceResponse;
import com.hospital.billing.repository.InvoiceRepository;
import com.hospital.common.correlation.CorrelationIds;
import com.hospital.common.dto.PageResponse;
import com.hospital.common.error.BusinessException;
import com.hospital.common.events.ExaminationCompletedEvent;
import com.hospital.common.events.InvoiceEvent;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvoiceService {

    private static final Logger LOG = LoggerFactory.getLogger(InvoiceService.class);
    private static final String DEFAULT_CURRENCY = "VND";

    private final InvoiceRepository repository;
    private final OutboxService outbox;
    private final MeterRegistry meters;

    public InvoiceService(InvoiceRepository repository, OutboxService outbox, MeterRegistry meters) {
        this.repository = repository;
        this.outbox = outbox;
        this.meters = meters;
    }

    /**
     * Tạo hóa đơn từ sự kiện khám xong. Idempotent theo examinationId: nhận lặp sự kiện (at-least-once)
     * không tạo hóa đơn thứ hai. Nếu hai bản sao chạy đồng thời, unique constraint làm một bản
     * ném DataIntegrityViolationException để listener bỏ qua.
     */
    @Transactional
    public void createFromExamination(ExaminationCompletedEvent event) {
        if (repository.existsByExaminationId(event.examinationId())) {
            LOG.info("invoice_already_exists examinationId={}", event.examinationId());
            return;
        }
        Invoice invoice = newInvoice(event.examinationId(), event.appointmentId(), event.patientId(),
                event.serviceFee(), event.currency() == null ? DEFAULT_CURRENCY : event.currency(),
                "Phí khám bệnh (mô phỏng)");
        repository.saveAndFlush(invoice);
        publish(invoice, InvoiceEvent.CREATED, Topology.INVOICE_CREATED);
    }

    /** Tạo hóa đơn thủ công (gọi qua REST, được bảo vệ bởi Idempotency-Key ở controller). */
    @Transactional
    public InvoiceResponse createManual(CreateInvoiceRequest request) {
        if (request.examinationId() != null && repository.existsByExaminationId(request.examinationId())) {
            throw BusinessException.conflict("INVOICE_ALREADY_EXISTS", "Lần khám này đã có hóa đơn");
        }
        Invoice invoice = newInvoice(request.examinationId(), request.appointmentId(), request.patientId(),
                request.amount(), DEFAULT_CURRENCY, request.description());
        try {
            repository.saveAndFlush(invoice);
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("INVOICE_ALREADY_EXISTS", "Lần khám này đã có hóa đơn");
        }
        publish(invoice, InvoiceEvent.CREATED, Topology.INVOICE_CREATED);
        return InvoiceResponse.from(invoice);
    }

    @Transactional
    public InvoiceResponse pay(UUID id, PaymentMethod method) {
        Invoice invoice = find(id);
        if (invoice.pay(method)) {
            repository.saveAndFlush(invoice);
            publish(invoice, InvoiceEvent.PAID, Topology.INVOICE_PAID);
            meters.counter("hospital.invoices.paid").increment();
            LOG.info("invoice_paid invoiceId={} invoiceNo={}", id, invoice.getInvoiceNo());
        }
        return InvoiceResponse.from(invoice);
    }

    @Transactional(readOnly = true)
    public InvoiceResponse get(UUID id) {
        return InvoiceResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceResponse> list(UUID patientId, UUID examinationId, InvoiceStatus status, int page,
                                              int size) {
        Specification<Invoice> spec = (root, query, cb) -> cb.conjunction();
        if (patientId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("patientId"), patientId));
        }
        if (examinationId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("examinationId"), examinationId));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        PageRequest pageRequest = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.of(repository.findAll(spec, pageRequest), InvoiceResponse::from);
    }

    private Invoice newInvoice(UUID examinationId, UUID appointmentId, UUID patientId,
                               java.math.BigDecimal amount, String currency, String description) {
        String number = String.format("INV-%s-%06d",
                LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE),
                repository.nextInvoiceNumber());
        Invoice invoice = new Invoice(number, examinationId, appointmentId, patientId, amount, currency,
                description);
        meters.counter("hospital.invoices.created").increment();
        LOG.info("invoice_created invoiceId={} invoiceNo={} examinationId={}", invoice.getId(), number,
                examinationId);
        return invoice;
    }

    private Invoice find(UUID id) {
        return repository.findById(id).orElseThrow(() -> BusinessException.notFound("INVOICE_NOT_FOUND",
                "Không tìm thấy hóa đơn " + id));
    }

    private void publish(Invoice invoice, String eventType, String routingKey) {
        UUID eventId = UUID.randomUUID();
        InvoiceEvent event = new InvoiceEvent(eventId, eventType, Instant.now(), CorrelationIds.current(),
                invoice.getId(), invoice.getInvoiceNo(), invoice.getExaminationId(), invoice.getPatientId(),
                invoice.getAmount(), invoice.getCurrency(), invoice.getStatus().name());
        outbox.append(eventId, routingKey, eventType, invoice.getId().toString(), event);
    }
}
