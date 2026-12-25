package com.hospital.appointment.web;

import com.hospital.appointment.domain.AppointmentStatus;
import com.hospital.appointment.dto.AppointmentResponse;
import com.hospital.appointment.dto.CancelRequest;
import com.hospital.appointment.dto.CreateAppointmentRequest;
import com.hospital.appointment.dto.RescheduleRequest;
import com.hospital.appointment.dto.SlotView;
import com.hospital.appointment.service.AppointmentService;
import com.hospital.common.dto.PageResponse;
import com.hospital.common.idempotency.IdempotencyService;
import com.hospital.common.idempotency.IdempotentResult;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.Role;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private static final String SCOPE_CREATE = "appointment.create";

    private final AppointmentService service;
    private final IdempotencyService idempotency;

    public AppointmentController(AppointmentService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    /** Bắt buộc header Idempotency-Key: gửi lại cùng key sẽ nhận lại đúng lịch hẹn đã tạo. */
    @PostMapping
    public ResponseEntity<AppointmentResponse> create(
            @RequestHeader(IdempotencyService.HEADER) String idempotencyKey,
            @Valid @RequestBody CreateAppointmentRequest request,
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        // Kiểm tra quyền TRƯỚC khi chiếm Idempotency-Key.
        user.requirePrivilegedOrPatient(request.patientId());
        IdempotentResult<AppointmentResponse> result = idempotency.execute(SCOPE_CREATE, idempotencyKey,
                idempotency.hash(request), AppointmentResponse.class,
                // Gọi REST ngoài transaction; ghi lịch + đánh dấu COMPLETED trong cùng một transaction.
                () -> service.prepare(request), service::book);
        return ResponseEntity.created(URI.create("/api/appointments/" + result.value().id()))
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.value());
    }

    @GetMapping("/{id}")
    public AppointmentResponse get(@PathVariable UUID id,
                                   @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        AppointmentResponse appointment = service.get(id);
        if (user.role() != Role.SERVICE) {
            user.require(user.isPrivileged() || isOwner(user, appointment));
        }
        return appointment;
    }

    @GetMapping
    public PageResponse<AppointmentResponse> list(@RequestParam(required = false) UUID patientId,
                                                  @RequestParam(required = false) UUID doctorId,
                                                  @RequestParam(required = false) AppointmentStatus status,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size,
                                                  @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        UUID patientScope = patientId;
        UUID doctorScope = doctorId;
        if (user.role() == Role.PATIENT) {
            patientScope = user.scopeToSelf(patientId);
        } else if (user.role() == Role.DOCTOR) {
            doctorScope = user.scopeToSelf(doctorId);
        } else {
            user.requirePrivileged();
        }
        return service.list(patientScope, doctorScope, status, page, size);
    }

    @GetMapping("/available-slots")
    public List<SlotView> availableSlots(@RequestParam UUID doctorId,
                                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                         LocalDate date) {
        return service.availableSlots(doctorId, date);
    }

    @PutMapping("/{id}/reschedule")
    public AppointmentResponse reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest request,
                                          @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        requireOwnerOrPrivileged(user, id);
        return service.reschedule(id, request.newSlotStart());
    }

    @PostMapping("/{id}/confirm")
    public AppointmentResponse confirm(@PathVariable UUID id,
                                       @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        // Bệnh nhân không tự xác nhận lịch của mình.
        if (!user.isPrivileged()) {
            user.require(user.isDoctor(service.get(id).doctorId()));
        }
        return service.confirm(id);
    }

    @PostMapping("/{id}/cancel")
    public AppointmentResponse cancel(@PathVariable UUID id,
                                      @Valid @RequestBody(required = false) CancelRequest request,
                                      @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        requireOwnerOrPrivileged(user, id);
        return service.cancel(id, request == null ? null : request.reason());
    }

    private void requireOwnerOrPrivileged(CurrentUser user, UUID appointmentId) {
        if (!user.isPrivileged()) {
            user.require(isOwner(user, service.get(appointmentId)));
        }
    }

    private static boolean isOwner(CurrentUser user, AppointmentResponse appointment) {
        return user.isPatient(appointment.patientId()) || user.isDoctor(appointment.doctorId());
    }
}
