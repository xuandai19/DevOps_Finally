package com.hospital.billing.repository;

import com.hospital.billing.domain.Invoice;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID>, JpaSpecificationExecutor<Invoice> {

    boolean existsByExaminationId(UUID examinationId);

    @Query(value = "SELECT nextval('invoice_no_seq')", nativeQuery = true)
    Long nextInvoiceNumber();
}
