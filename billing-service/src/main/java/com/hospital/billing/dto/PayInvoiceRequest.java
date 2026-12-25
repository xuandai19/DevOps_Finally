package com.hospital.billing.dto;

import com.hospital.billing.domain.PaymentMethod;
import jakarta.validation.constraints.NotNull;

public record PayInvoiceRequest(@NotNull PaymentMethod method) {
}
