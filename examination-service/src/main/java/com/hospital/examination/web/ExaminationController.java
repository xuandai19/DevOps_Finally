package com.hospital.examination.web;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.Role;
import com.hospital.examination.dto.CreateExaminationRequest;
import com.hospital.examination.dto.ExaminationResponse;
import com.hospital.examination.service.ExaminationService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/examinations")
public class ExaminationController {

    private final ExaminationService service;

    public ExaminationController(ExaminationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ExaminationResponse> record(@Valid @RequestBody CreateExaminationRequest request,
                                                      @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.require(user.isPrivileged() || user.role() == Role.DOCTOR);
        ExaminationResponse created = service.record(request, user);
        return ResponseEntity.created(URI.create("/api/examinations/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    public ExaminationResponse get(@PathVariable UUID id,
                                   @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        ExaminationResponse examination = service.get(id);
        user.require(user.isPrivileged() || user.isPatient(examination.patientId())
                || user.isDoctor(examination.doctorId()));
        return examination;
    }

    @GetMapping
    public PageResponse<ExaminationResponse> listByPatient(@RequestParam UUID patientId,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size,
                                                           @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        // Bác sĩ chỉ thấy các lần khám do chính mình thực hiện.
        if (user.role() == Role.DOCTOR) {
            return service.listByPatientAndDoctor(patientId, user.id(), page, size);
        }
        user.requirePrivilegedOrPatient(patientId);
        return service.listByPatient(patientId, page, size);
    }
}
