CREATE SEQUENCE doctor_code_seq START WITH 1000 INCREMENT BY 1;

CREATE TABLE doctors (
    id               UUID          PRIMARY KEY,
    doctor_code      VARCHAR(20)   NOT NULL UNIQUE,
    full_name        VARCHAR(150)  NOT NULL,
    specialty        VARCHAR(100)  NOT NULL,
    email            VARCHAR(150),
    phone            VARCHAR(20),
    consultation_fee NUMERIC(12, 2) NOT NULL CHECK (consultation_fee >= 0),
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_doctors_specialty ON doctors (lower(specialty));

CREATE TABLE work_schedules (
    id           UUID     PRIMARY KEY,
    doctor_id    UUID     NOT NULL REFERENCES doctors (id) ON DELETE CASCADE,
    day_of_week  SMALLINT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    start_time   TIME     NOT NULL,
    end_time     TIME     NOT NULL,
    slot_minutes INTEGER  NOT NULL CHECK (slot_minutes BETWEEN 5 AND 240),
    CONSTRAINT ck_work_schedule_range CHECK (end_time > start_time),
    CONSTRAINT uq_work_schedule UNIQUE (doctor_id, day_of_week, start_time)
);

CREATE INDEX idx_work_schedules_doctor ON work_schedules (doctor_id);
