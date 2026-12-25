package com.hospital.common.security;

import com.hospital.common.error.BusinessException;
import java.util.UUID;

/** Danh tính đã được xác minh của request và các quy tắc role/ownership dùng ở controller. */
public record CurrentUser(UUID id, Role role) {

    public static final String REQUEST_ATTRIBUTE = "hospital.currentUser";

    public boolean isPrivileged() {
        return role == Role.STAFF || role == Role.ADMIN;
    }

    public boolean isPatient(UUID patientId) {
        return role == Role.PATIENT && id.equals(patientId);
    }

    public boolean isDoctor(UUID doctorId) {
        return role == Role.DOCTOR && id.equals(doctorId);
    }

    public void require(boolean allowed) {
        if (!allowed) {
            throw BusinessException.forbidden("ACCESS_DENIED", "Bạn không có quyền thực hiện thao tác này");
        }
    }

    public void requirePrivileged() {
        require(isPrivileged());
    }

    public void requirePrivilegedOrPatient(UUID patientId) {
        require(isPrivileged() || isPatient(patientId));
    }

    /**
     * Phạm vi lọc theo chủ sở hữu: người dùng thường chỉ được lọc theo chính mình. Bỏ trống → tự gán ID của họ,
     * truyền ID người khác → 403.
     */
    public UUID scopeToSelf(UUID requested) {
        require(requested == null || requested.equals(id));
        return id;
    }
}
