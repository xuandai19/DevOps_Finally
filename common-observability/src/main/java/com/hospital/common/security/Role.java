package com.hospital.common.security;

/** Vai trò người dùng. SERVICE chỉ dành cho lời gọi nội bộ giữa các service, không cấp qua token người dùng. */
public enum Role {
    PATIENT, DOCTOR, STAFF, ADMIN, SERVICE
}
