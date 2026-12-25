package com.hospital.billing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InvoiceTest {

    private Invoice invoice() {
        return new Invoice("INV-20261221-000001", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("200000"), "VND", "Phi kham");
    }

    @Test
    void startsPending() {
        assertThat(invoice().getStatus()).isEqualTo(InvoiceStatus.PENDING);
    }

    @Test
    void payIsIdempotent() {
        Invoice invoice = invoice();
        assertThat(invoice.pay(PaymentMethod.CASH)).isTrue();
        assertThat(invoice.pay(PaymentMethod.CARD)).isFalse();
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(invoice.getPaymentMethod()).isEqualTo(PaymentMethod.CASH);
        assertThat(invoice.getPaidAt()).isNotNull();
    }
}
