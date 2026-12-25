package com.hospital.billing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hospital.billing.domain.Invoice;
import com.hospital.billing.domain.InvoiceStatus;
import com.hospital.billing.domain.PaymentMethod;
import com.hospital.billing.dto.CreateInvoiceRequest;
import com.hospital.billing.dto.InvoiceResponse;
import com.hospital.billing.repository.InvoiceRepository;
import com.hospital.common.error.BusinessException;
import com.hospital.common.events.ExaminationCompletedEvent;
import com.hospital.common.messaging.Topology;
import com.hospital.common.outbox.OutboxService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

class InvoiceServiceTest {

    private InvoiceRepository repository;
    private OutboxService outbox;
    private InvoiceService service;

    private final UUID examinationId = UUID.randomUUID();
    private final ExaminationCompletedEvent event = new ExaminationCompletedEvent(UUID.randomUUID(), Instant.now(),
            "corr-1", examinationId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            new BigDecimal("250000"), "VND");

    @BeforeEach
    void setUp() {
        repository = mock(InvoiceRepository.class);
        outbox = mock(OutboxService.class);
        service = new InvoiceService(repository, outbox, new SimpleMeterRegistry());
        when(repository.nextInvoiceNumber()).thenReturn(7L);
    }

    @Test
    void createsInvoiceFromExaminationAndPublishesEvent() {
        service.createFromExamination(event);

        verify(repository).saveAndFlush(any(Invoice.class));
        verify(outbox).append(any(UUID.class), eq(Topology.INVOICE_CREATED), eq("InvoiceCreated"), any(), any());
    }

    @Test
    void duplicateExaminationEventDoesNotCreateSecondInvoice() {
        when(repository.existsByExaminationId(examinationId)).thenReturn(true);

        service.createFromExamination(event);

        verify(repository, never()).saveAndFlush(any());
        verify(outbox, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void manualCreateRejectsExaminationThatAlreadyHasInvoice() {
        when(repository.existsByExaminationId(examinationId)).thenReturn(true);
        CreateInvoiceRequest request = new CreateInvoiceRequest(examinationId, null, UUID.randomUUID(),
                new BigDecimal("100000"), null);

        assertThatThrownBy(() -> service.createManual(request)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo("INVOICE_ALREADY_EXISTS"));
    }

    @Test
    void payingTwiceOnlyPublishesOnePaidEvent() {
        Invoice invoice = new Invoice("INV-1", examinationId, null, UUID.randomUUID(), new BigDecimal("100000"),
                "VND", null);
        when(repository.findById(invoice.getId())).thenReturn(Optional.of(invoice));

        InvoiceResponse first = service.pay(invoice.getId(), PaymentMethod.CARD);
        InvoiceResponse second = service.pay(invoice.getId(), PaymentMethod.CARD);

        assertThat(first.status()).isEqualTo(InvoiceStatus.PAID);
        assertThat(second.status()).isEqualTo(InvoiceStatus.PAID);
        verify(outbox).append(any(UUID.class), eq(Topology.INVOICE_PAID), any(), any(), any());
    }

    @Test
    void manualCreateGetAndList() {
        InvoiceResponse created = service.createManual(new CreateInvoiceRequest(null, null, UUID.randomUUID(),
                new BigDecimal("100000"), "Thu cong"));
        Invoice stored = new Invoice("INV-2", null, null, created.patientId(), BigDecimal.TEN, "VND", null);
        when(repository.findById(stored.getId())).thenReturn(Optional.of(stored));
        when(repository.findAll(org.mockito.ArgumentMatchers.<Specification<Invoice>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(stored)));

        assertThat(created.status()).isEqualTo(InvoiceStatus.PENDING);
        assertThat(service.get(stored.getId()).invoiceNo()).isEqualTo("INV-2");
        assertThat(service.list(created.patientId(), null, InvoiceStatus.PENDING, 0, 20).content()).hasSize(1);
    }
}
