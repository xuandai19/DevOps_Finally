package com.hospital.doctor.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record DoctorRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotBlank @Size(max = 100) String specialty,
        @Email @Size(max = 150) String email,
        @Pattern(regexp = "^\\+?[0-9]{9,15}$", message = "phải gồm 9-15 chữ số") String phone,
        @NotNull @DecimalMin("0.00") BigDecimal consultationFee) {
}
