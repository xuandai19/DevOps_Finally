package com.hospital.doctor.domain;

import java.time.Instant;

public record TimeSlot(Instant start, Instant end) {
}
