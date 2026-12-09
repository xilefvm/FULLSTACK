-- NominaCore V2: Auditoría de ficheros (SHA-256) y métricas exactas de idempotencia por ejecución

CREATE TABLE IF NOT EXISTS payroll_file_audit (
    id                      BIGSERIAL PRIMARY KEY,
    file_name               VARCHAR(255) NOT NULL,
    sha256_hash             VARCHAR(64)  NOT NULL,
    file_size_bytes         BIGINT       NOT NULL,
    uploaded_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_job_execution_id   BIGINT,
    CONSTRAINT uq_payroll_file_sha256 UNIQUE (sha256_hash)
);

CREATE TABLE IF NOT EXISTS payroll_job_metrics (
    job_execution_id        BIGINT PRIMARY KEY,
    execution_mode          VARCHAR(16) NOT NULL DEFAULT 'SEQUENTIAL',
    inserted_count          BIGINT      NOT NULL DEFAULT 0,
    duplicate_count         BIGINT      NOT NULL DEFAULT 0,
    skipped_count           BIGINT      NOT NULL DEFAULT 0,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
