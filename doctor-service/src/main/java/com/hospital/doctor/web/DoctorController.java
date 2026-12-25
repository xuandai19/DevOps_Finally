package com.hospital.doctor.web;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.security.CurrentUser;
import com.hospital.doctor.dto.DoctorRequest;
import com.hospital.doctor.dto.DoctorResponse;
import com.hospital.doctor.dto.ScheduleRequest;
import com.hospital.doctor.dto.ScheduleResponse;
import com.hospital.doctor.dto.SlotResponse;
import com.hospital.doctor.service.DoctorService;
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
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/doctors")
public class DoctorController {

    private final DoctorService service;

    public DoctorController(DoctorService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<DoctorResponse> create(@Valid @RequestBody DoctorRequest request,
                                                 @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivileged();
        DoctorResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/doctors/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<DoctorResponse> list(@RequestParam(required = false) String specialty,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return service.list(specialty, page, size);
    }

    @GetMapping("/{id}")
    public DoctorResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/schedules")
    public ResponseEntity<ScheduleResponse> addSchedule(@PathVariable UUID id,
                                                        @Valid @RequestBody ScheduleRequest request,
                                                        @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivileged();
        return ResponseEntity.status(201).body(service.addSchedule(id, request));
    }

    @GetMapping("/{id}/schedules")
    public List<ScheduleResponse> schedules(@PathVariable UUID id) {
        return service.listSchedules(id);
    }

    @GetMapping("/{id}/working-slots")
    public List<SlotResponse> workingSlots(@PathVariable UUID id,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                           LocalDate date) {
        return service.workingSlots(id, date);
    }
}
