package com.hospital.patient.web;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.Role;
import com.hospital.patient.dto.PatientRequest;
import com.hospital.patient.dto.PatientResponse;
import com.hospital.patient.service.PatientService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/patients")
public class PatientController {

    private final PatientService service;

    public PatientController(PatientService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<PatientResponse> create(@Valid @RequestBody PatientRequest request,
                                                  @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivileged();
        PatientResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/patients/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public PatientResponse get(@PathVariable UUID id,
                               @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        // SERVICE: appointment-service cần kiểm tra bệnh nhân tồn tại.
        if (user.role() != Role.SERVICE) {
            user.requirePrivilegedOrPatient(id);
        }
        return service.get(id);
    }

    @GetMapping
    public PageResponse<PatientResponse> list(@RequestParam(required = false) String keyword,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        if (user.role() == Role.PATIENT) {
            return service.listOwn(user.id(), page, size);
        }
        user.requirePrivileged();
        return service.list(keyword, page, size);
    }

    @PutMapping("/{id}")
    public PatientResponse update(@PathVariable UUID id, @Valid @RequestBody PatientRequest request,
                                  @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivilegedOrPatient(id);
        return service.update(id, request);
    }
}
