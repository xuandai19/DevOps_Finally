package com.hospital.billing.domain;

import com.hospital.common.error.BusinessException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Hóa đơn và trạng thái thanh toán mô phỏng. */
@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    private UUID id;

    @Column(name = "invoice_no", nullable = false, updatable = false)
    private String invoiceNo;

    @Column(name = "examination_id", updatable = false)
    private UUID examinationId;

    @Column(name = "appointment_id", updatable = false)
    private UUID appointmentId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private String currency;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvoiceStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method")
    private PaymentMethod paymentMethod;

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    protected Invoice() {
    }

    public Invoice(String invoiceNo, UUID examinationId, UUID appointmentId, UUID patientId, BigDecimal amount,
                   String currency, String description) {
        this.id = UUID.randomUUID();
        this.invoiceNo = invoiceNo;
        this.examinationId = examinationId;
        this.appointmentId = appointmentId;
        this.patientId = patientId;
        this.amount = amount;
        this.currency = currency;
        this.description = description;
        this.status = InvoiceStatus.PENDING;
        this.createdAt = Instant.now();
    }

    /** PENDING → PAID. Trả về false nếu đã thanh toán (gọi lặp lại vô hại). */
    public boolean pay(PaymentMethod method) {
        if (status == InvoiceStatus.PAID) {
            return false;
        }
        if (status == InvoiceStatus.CANCELLED) {
            throw BusinessException.conflict("INVOICE_CANCELLED", "Hóa đơn đã bị hủy nên không thể thanh toán");
        }
        this.status = InvoiceStatus.PAID;
        this.paymentMethod = method;
        this.paidAt = Instant.now();
        return true;
    }

    public UUID getId() {
        return id;
    }

    public String getInvoiceNo() {
        return invoiceNo;
    }

    public UUID getExaminationId() {
        return examinationId;
    }

    public UUID getAppointmentId() {
        return appointmentId;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDescription() {
        return description;
    }

    public InvoiceStatus getStatus() {
        return status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }
}
