package com.hospital.examination.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateExaminationRequest(
        @NotNull UUID appointmentId,
        @Size(max = 2000) String symptoms,
        @NotBlank @Size(max = 2000) String diagnosis,
        @Size(max = 2000) String prescription,
        @DecimalMin("0.00") BigDecimal serviceFee) {
}
