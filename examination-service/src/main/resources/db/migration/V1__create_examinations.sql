CREATE TABLE examinations (
    id             UUID           PRIMARY KEY,
    appointment_id UUID           NOT NULL,
    patient_id     UUID           NOT NULL,
    doctor_id      UUID           NOT NULL,
    symptoms       TEXT,
    diagnosis      TEXT           NOT NULL,
    prescription   TEXT,
    service_fee    NUMERIC(12, 2) NOT NULL CHECK (service_fee >= 0),
    currency       VARCHAR(3)     NOT NULL DEFAULT 'VND',
    examined_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    -- Mỗi lịch hẹn chỉ có một kết quả khám: chống ghi trùng khi client gửi lặp.
    CONSTRAINT uq_examination_appointment UNIQUE (appointment_id)
);

CREATE INDEX idx_examinations_patient ON examinations (patient_id, examined_at DESC);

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
