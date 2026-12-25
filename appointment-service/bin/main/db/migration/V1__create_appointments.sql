CREATE TABLE appointments (
    id            UUID         PRIMARY KEY,
    patient_id    UUID         NOT NULL,
    doctor_id     UUID         NOT NULL,
    slot_start    TIMESTAMPTZ  NOT NULL,
    slot_end      TIMESTAMPTZ  NOT NULL,
    status        VARCHAR(20)  NOT NULL CHECK (status IN ('BOOKED', 'CONFIRMED', 'CANCELLED', 'COMPLETED')),
    reason        VARCHAR(255),
    cancel_reason VARCHAR(255),
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_appointment_slot_range CHECK (slot_end > slot_start)
);

-- Chống đặt trùng ở tầng CSDL: một bác sĩ / một bệnh nhân chỉ có tối đa 1 lịch "đang hiệu lực"
-- tại một thời điểm. Lịch đã hủy hoặc hoàn tất không chiếm khung giờ.
CREATE UNIQUE INDEX uq_appointment_doctor_slot_active
    ON appointments (doctor_id, slot_start) WHERE status IN ('BOOKED', 'CONFIRMED');

CREATE UNIQUE INDEX uq_appointment_patient_slot_active
    ON appointments (patient_id, slot_start) WHERE status IN ('BOOKED', 'CONFIRMED');

CREATE INDEX idx_appointments_patient ON appointments (patient_id, slot_start DESC);
CREATE INDEX idx_appointments_doctor_slot ON appointments (doctor_id, slot_start);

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
