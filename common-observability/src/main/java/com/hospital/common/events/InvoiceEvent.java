package com.hospital.common.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Sự kiện hóa đơn: InvoiceCreated / InvoicePaid. */
public record InvoiceEvent(UUID eventId, String eventType, Instant occurredAt, String correlationId,
                           UUID invoiceId, String invoiceNo, UUID examinationId, UUID patientId,
                           BigDecimal amount, String currency, String status) {

    public static final String CREATED = "InvoiceCreated";
    public static final String PAID = "InvoicePaid";
}
