CREATE TABLE notifications (
    id             UUID         PRIMARY KEY,
    -- event_id UNIQUE: nhận lặp cùng một sự kiện (at-least-once) không tạo thông báo thứ hai.
    event_id       UUID         NOT NULL,
    event_type     VARCHAR(64)  NOT NULL,
    patient_id     UUID         NOT NULL,
    channel        VARCHAR(32)  NOT NULL DEFAULT 'SIMULATED_SMS',
    title          VARCHAR(150) NOT NULL,
    content        VARCHAR(500) NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'SENT',
    correlation_id VARCHAR(64),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_notification_event UNIQUE (event_id)
);

CREATE INDEX idx_notifications_patient ON notifications (patient_id, created_at DESC);
