/**
 * Modelos TypeScript estrictos alineados con los DTOs de PayrollJobController y GlobalExceptionHandler.
 */

export type InputFormat = 'CSV' | 'JSON';

export type BatchStatus =
  | 'STARTING'
  | 'STARTED'
  | 'STOPPING'
  | 'STOPPED'
  | 'COMPLETED'
  | 'FAILED'
  | 'ABANDONED'
  | 'UNKNOWN';

export interface GenerateDatasetRequest {
  format: InputFormat;
  count: number;
  invalidRate: number;
  period: string;
  fileName?: string;
}

export interface GenerateDatasetResponse {
  filePath: string;
  format: string;
  records: number;
  invalidRate: number;
}

export type ExecutionMode = 'SEQUENTIAL' | 'PARALLEL';

export interface LaunchJobRequest {
  inputFile: string;
  inputFormat?: InputFormat | '';
  executionMode: ExecutionMode;
}

export interface LaunchJobResponse {
  jobExecutionId: number;
  status: BatchStatus;
  executionMode: ExecutionMode;
  sha256: string;
  alreadyProcessed: boolean;
  previousJobExecutionId: number | null;
  errorReportUrl: string;
}

/** Respuesta de POST /api/v1/datasets/upload (DatasetFileService.StoredFile). */
export interface UploadedFile {
  fileName: string;
  sizeBytes: number;
  sha256: string;
  alreadyProcessed: boolean;
  previousJobExecutionId: number | null;
}

/** Métricas exactas de idempotencia de una ejecución (payroll_job_metrics). */
export interface JobMetrics {
  executionMode: ExecutionMode;
  insertedCount: number;
  duplicateCount: number;
  skippedCount: number;
}

export interface StepSummary {
  stepName: string;
  readCount: number;
  writeCount: number;
  skipCount: number;
  status: BatchStatus;
}

export interface JobStatusResponse {
  jobExecutionId: number;
  status: BatchStatus;
  executionMode: ExecutionMode;
  startTime: string;
  endTime: string;
  errorReportPath: string;
  metrics: JobMetrics;
  steps: StepSummary[];
}

/** Página genérica devuelta por los endpoints paginados (PayrollQueryService.Page). */
export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

/** Fila del historial persistido (GET /api/v1/jobs). */
export interface JobHistoryRow {
  job_execution_id: number;
  status: BatchStatus;
  start_time: string | null;
  end_time: string | null;
  input_file: string | null;
  execution_mode: ExecutionMode;
  read_count: number;
  write_count: number;
  skipped_count: number;
  inserted_count: number;
  duplicate_count: number;
}

/** Muestra de un error concreto dentro de un grupo. */
export interface ErrorSample {
  line_number: number | null;
  employee_id: string | null;
  error_message: string;
}

/** Grupo de errores por código (GET /api/v1/jobs/{id}/errors/summary). */
export interface ErrorGroup {
  errorCode: string;
  count: number;
  samples: ErrorSample[];
}

export interface ErrorSummary {
  jobExecutionId: number;
  totalErrors: number;
  groups: ErrorGroup[];
}

/** Fila de auditoría de nómina (GET /api/v1/payrolls). El IBAN nunca se expone; tax_id va enmascarado. */
export interface PayrollRow {
  id: number;
  job_execution_id: number;
  employee_id: string;
  tax_id: string;
  full_name: string;
  payroll_period: string;
  contract_type: string;
  gross_salary: number;
  irpf_rate: number;
  irpf_amount: number;
  ss_employee_amount: number;
  ss_employer_amount: number;
  net_salary: number;
  currency: string;
  processed_at: string;
}

/**
 * Formato estándar RFC 7807 devuelto por GlobalExceptionHandler en Spring Boot.
 */
export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
}

