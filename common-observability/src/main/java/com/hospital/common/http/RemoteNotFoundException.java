package com.hospital.common.http;

/** Service được gọi trả về 404; caller tự dịch sang lỗi nghiệp vụ phù hợp (vd. PATIENT_NOT_FOUND). */
public class RemoteNotFoundException extends RuntimeException {

    public RemoteNotFoundException(String message) {
        super(message);
    }
}
