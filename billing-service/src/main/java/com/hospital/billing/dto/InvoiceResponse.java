package com.hospital.billing.dto;

import com.hospital.billing.domain.Invoice;
import com.hospital.billing.domain.InvoiceStatus;
import com.hospital.billing.domain.PaymentMethod;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record InvoiceResponse(UUID id, String invoiceNo, UUID examinationId, UUID appointmentId, UUID patientId,
                              BigDecimal amount, String currency, String description, InvoiceStatus status,
                              PaymentMethod paymentMethod, Instant createdAt, Instant paidAt) {

    public static InvoiceResponse from(Invoice i) {
        return new InvoiceResponse(i.getId(), i.getInvoiceNo(), i.getExaminationId(), i.getAppointmentId(),
                i.getPatientId(), i.getAmount(), i.getCurrency(), i.getDescription(), i.getStatus(),
                i.getPaymentMethod(), i.getCreatedAt(), i.getPaidAt());
    }
}
