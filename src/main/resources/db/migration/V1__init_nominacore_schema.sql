-- NominaCore Enterprise Schema
-- Spring Batch tables (BATCH_*) are managed by Spring Batch (initialize-schema: always)

CREATE TABLE IF NOT EXISTS payroll_records (
    id                  BIGSERIAL PRIMARY KEY,
    idempotency_key     VARCHAR(64)    NOT NULL,
    job_execution_id    BIGINT         NOT NULL,
    employee_id         VARCHAR(32)    NOT NULL,
    tax_id              VARCHAR(20)    NOT NULL,
    full_name           VARCHAR(150)   NOT NULL,
    payroll_period      VARCHAR(7)     NOT NULL, -- YYYY-MM
    contract_type       VARCHAR(24)    NOT NULL,
    iban                VARCHAR(34)    NOT NULL,
    base_salary         NUMERIC(14, 2) NOT NULL,
    overtime_pay        NUMERIC(14, 2) NOT NULL DEFAULT 0.00,
    bonuses             NUMERIC(14, 2) NOT NULL DEFAULT 0.00,
    gross_salary        NUMERIC(14, 2) NOT NULL,
    irpf_rate           NUMERIC(5, 4)  NOT NULL,
    irpf_amount         NUMERIC(14, 2) NOT NULL,
    ss_employee_amount  NUMERIC(14, 2) NOT NULL,
    ss_employer_amount  NUMERIC(14, 2) NOT NULL,
    net_salary          NUMERIC(14, 2) NOT NULL,
    currency            VARCHAR(3)     NOT NULL DEFAULT 'EUR',
    processed_at        TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_payroll_records_idempotency UNIQUE (idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_payroll_records_job_exec
    ON payroll_records (job_execution_id);

CREATE INDEX IF NOT EXISTS idx_payroll_records_period_emp
    ON payroll_records (payroll_period, employee_id);

CREATE TABLE IF NOT EXISTS payroll_processing_errors (
    id                  BIGSERIAL PRIMARY KEY,
    job_execution_id    BIGINT       NOT NULL,
    step_name           VARCHAR(100) NOT NULL,
    phase               VARCHAR(16)  NOT NULL, -- READ, PROCESS, WRITE
    line_number         BIGINT,
    employee_id         VARCHAR(64),
    error_code          VARCHAR(48)  NOT NULL,
    error_message       TEXT         NOT NULL,
    raw_payload         TEXT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_payroll_errors_job_exec
    ON payroll_processing_errors (job_execution_id, id);
