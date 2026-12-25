package com.hospital.billing.web;

import com.hospital.billing.domain.InvoiceStatus;
import com.hospital.billing.dto.CreateInvoiceRequest;
import com.hospital.billing.dto.InvoiceResponse;
import com.hospital.billing.dto.PayInvoiceRequest;
import com.hospital.billing.service.InvoiceService;
import com.hospital.common.dto.PageResponse;
import com.hospital.common.idempotency.IdempotencyService;
import com.hospital.common.idempotency.IdempotentResult;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.Role;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private static final String SCOPE_CREATE = "invoice.create";

    private final InvoiceService service;
    private final IdempotencyService idempotency;

    public InvoiceController(InvoiceService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    /** Bắt buộc Idempotency-Key: client gửi lặp (timeout, bấm hai lần) không tạo hai hóa đơn. */
    @PostMapping
    public ResponseEntity<InvoiceResponse> create(@RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
                                                  @Valid @RequestBody CreateInvoiceRequest request,
                                                  @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivileged();
        IdempotentResult<InvoiceResponse> result = idempotency.execute(SCOPE_CREATE, idempotencyKey,
                idempotency.hash(request), InvoiceResponse.class, () -> service.createManual(request));
        return ResponseEntity.created(URI.create("/api/invoices/" + result.value().id()))
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.value());
    }

    @GetMapping("/{id}")
    public InvoiceResponse get(@PathVariable UUID id,
                               @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        InvoiceResponse invoice = service.get(id);
        user.requirePrivilegedOrPatient(invoice.patientId());
        return invoice;
    }

    @GetMapping
    public PageResponse<InvoiceResponse> list(@RequestParam(required = false) UUID patientId,
                                              @RequestParam(required = false) UUID examinationId,
                                              @RequestParam(required = false) InvoiceStatus status,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        UUID patientScope = patientId;
        if (user.role() == Role.PATIENT) {
            patientScope = user.scopeToSelf(patientId);
        } else {
            user.requirePrivileged();
        }
        return service.list(patientScope, examinationId, status, page, size);
    }

    /** Thanh toán mô phỏng; idempotent theo trạng thái (đã PAID thì trả lại kết quả, không phát sự kiện mới). */
    @PostMapping("/{id}/pay")
    public InvoiceResponse pay(@PathVariable UUID id, @Valid @RequestBody PayInvoiceRequest request,
                               @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        if (!user.isPrivileged()) {
            user.requirePrivilegedOrPatient(service.get(id).patientId());
        }
        return service.pay(id, request.method());
    }
}
