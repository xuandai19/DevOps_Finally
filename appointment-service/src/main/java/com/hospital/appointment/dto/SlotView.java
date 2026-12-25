package com.hospital.appointment.dto;

import java.time.Instant;

/** Khung giờ khám (dùng cho cả dữ liệu nhận từ doctor-service lẫn danh sách giờ trống trả cho client). */
public record SlotView(Instant start, Instant end) {
}
