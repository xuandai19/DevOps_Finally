package com.hospital.notification.web;

import com.hospital.common.dto.PageResponse;
import com.hospital.common.security.CurrentUser;
import com.hospital.notification.dto.NotificationResponse;
import com.hospital.notification.service.NotificationService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /** Bắt buộc lọc theo bệnh nhân để không lộ thông báo của người khác. */
    @GetMapping
    public PageResponse<NotificationResponse> list(@RequestParam UUID patientId,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size,
                                                   @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser user) {
        user.requirePrivilegedOrPatient(patientId);
        return service.listByPatient(patientId, page, size);
    }
}
