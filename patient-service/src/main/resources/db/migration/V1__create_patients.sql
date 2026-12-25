CREATE SEQUENCE patient_code_seq START WITH 1000 INCREMENT BY 1;

CREATE TABLE patients (
    id            UUID         PRIMARY KEY,
    patient_code  VARCHAR(20)  NOT NULL UNIQUE,
    full_name     VARCHAR(150) NOT NULL,
    date_of_birth DATE         NOT NULL,
    gender        VARCHAR(10)  NOT NULL CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    phone         VARCHAR(20)  NOT NULL UNIQUE,
    email         VARCHAR(150),
    address       VARCHAR(255),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_patients_full_name ON patients (lower(full_name));
