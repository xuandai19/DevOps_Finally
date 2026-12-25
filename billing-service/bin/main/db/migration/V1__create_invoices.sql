CREATE SEQUENCE invoice_no_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE invoices (
    id             UUID           PRIMARY KEY,
    invoice_no     VARCHAR(32)    NOT NULL UNIQUE,
    examination_id UUID,
    appointment_id UUID,
    patient_id     UUID           NOT NULL,
    amount         NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    currency       VARCHAR(3)     NOT NULL DEFAULT 'VND',
    description    VARCHAR(255),
    status         VARCHAR(16)    NOT NULL CHECK (status IN ('PENDING', 'PAID', 'CANCELLED')),
    payment_method VARCHAR(16),
    version        BIGINT         NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    paid_at        TIMESTAMPTZ,
    -- Mỗi lần khám chỉ có tối đa một hóa đơn (NULL được phép lặp: hóa đơn tạo tay không gắn lần khám).
    CONSTRAINT uq_invoice_examination UNIQUE (examination_id)
);

CREATE INDEX idx_invoices_patient ON invoices (patient_id, created_at DESC);

CREATE TABLE idempotency_keys (
    scope         VARCHAR(64)  NOT NULL,
    idem_key      VARCHAR(128) NOT NULL,
    request_hash  VARCHAR(64)  NOT NULL,
    status        VARCHAR(16)  NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    response_body TEXT,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (scope, idem_key)
);

CREATE TABLE outbox_events (
    id             UUID         PRIMARY KEY,
    aggregate_id   VARCHAR(64)  NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    routing_key    VARCHAR(128) NOT NULL,
    payload        TEXT         NOT NULL,
    correlation_id VARCHAR(64),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at   TIMESTAMPTZ,
    attempts       INTEGER      NOT NULL DEFAULT 0,
    last_error     VARCHAR(500)
);

CREATE INDEX idx_outbox_unpublished ON outbox_events (created_at) WHERE published_at IS NULL;
