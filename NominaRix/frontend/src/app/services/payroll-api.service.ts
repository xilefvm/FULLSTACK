import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Observable, catchError, exhaustMap, takeWhile, throwError, timer } from 'rxjs';
import {
  BatchStatus,
  ErrorSummary,
  GenerateDatasetRequest,
  GenerateDatasetResponse,
  JobHistoryRow,
  JobStatusResponse,
  LaunchJobRequest,
  LaunchJobResponse,
  Page,
  PayrollRow,
  ProblemDetail,
  UploadedFile
} from '../models/payroll.models';

/**
 * Servicio HTTP tipado para interactuar con la API REST de Nominarix (`/api/v1`).
 *
 * <p><b>Decisiones de diseño:</b>
 * <ul>
 *   <li>Usa rutas relativas (`/api/v1/...`) para funcionar tanto con `proxy.conf.json` en desarrollo
 *       como detrás de Nginx en Docker Compose.</li>
 *   <li>Centraliza la normalización de errores RFC 7807 ({@link ProblemDetail}) para mostrar mensajes
 *       claros al operador.</li>
 * </ul></p>
 */
@Injectable({ providedIn: 'root' })
export class PayrollApiService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/v1';

  /**
   * Genera un dataset sintético CSV o JSON en el servidor.
   */
  generateDataset(req: GenerateDatasetRequest): Observable<GenerateDatasetResponse> {
    let params = new HttpParams()
      .set('format', req.format)
      .set('count', req.count.toString())
      .set('invalidRate', req.invalidRate.toString())
      .set('period', req.period);

    if (req.fileName && req.fileName.trim().length > 0) {
      params = params.set('fileName', req.fileName.trim());
    }

    return this.http
      .post<GenerateDatasetResponse>(`${this.baseUrl}/datasets/generate`, null, { params })
      .pipe(catchError((err) => this.handleError(err)));
  }

  /**
   * Lanza una ejecución de `payrollProcessingJob` sobre un fichero existente.
   */
  launchJob(req: LaunchJobRequest): Observable<LaunchJobResponse> {
    return this.http
      .post<LaunchJobResponse>(`${this.baseUrl}/jobs/payroll`, req)
      .pipe(catchError((err) => this.handleError(err)));
  }

  /**
   * Consulta el estado puntual de una ejecución por su ID.
   */
  getJobStatus(executionId: number): Observable<JobStatusResponse> {
    return this.http
      .get<JobStatusResponse>(`${this.baseUrl}/jobs/${executionId}`)
      .pipe(catchError((err) => this.handleError(err)));
  }

  /**
   * Realiza polling cada {@code intervalMs} ms hasta que el job alcanza un estado terminal
   * ({@code COMPLETED}, {@code FAILED}, {@code STOPPED}, {@code ABANDONED}).
   */
  pollJobStatus(executionId: number, intervalMs = 1500): Observable<JobStatusResponse> {
    return timer(0, intervalMs).pipe(
      exhaustMap(() => this.getJobStatus(executionId)),
      takeWhile((res) => !this.isTerminalStatus(res.status), true)
    );
  }

  /**
   * Descarga el informe PDF de errores como {@link Blob}.
   */
  downloadErrorReport(executionId: number): Observable<Blob> {
    return this.http
      .get(`${this.baseUrl}/jobs/${executionId}/error-report`, { responseType: 'blob' })
      .pipe(catchError((err) => this.handleError(err)));
  }

  /**
   * Sube un fichero CSV o JSON al backend. El servidor valida extensión y tamaño,
   * y avisa si el contenido (SHA-256) ya fue procesado antes.
   */
  uploadDataset(file: File): Observable<UploadedFile> {
    const form = new FormData();
    form.append('file', file, file.name);
    return this.http
      .post<UploadedFile>(`${this.baseUrl}/datasets/upload`, form)
      .pipe(catchError((err) => this.handleError(err)));
  }

  /** Historial paginado de ejecuciones persistido en PostgreSQL. */
  listJobs(page: number, size: number): Observable<Page<JobHistoryRow>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http
      .get<Page<JobHistoryRow>>(`${this.baseUrl}/jobs`, { params })
      .pipe(catchError((err) => this.handleError(err)));
  }

  /** Errores de un job agrupados por código de motivo, con muestras. */
  getErrorSummary(executionId: number, samples = 3): Observable<ErrorSummary> {
    const params = new HttpParams().set('samples', samples);
    return this.http
      .get<ErrorSummary>(`${this.baseUrl}/jobs/${executionId}/errors/summary`, { params })
      .pipe(catchError((err) => this.handleError(err)));
  }

  /** URL directa del CSV de errores para reproceso (descarga gestionada por el navegador). */
  errorCsvUrl(executionId: number): string {
    return `${this.baseUrl}/jobs/${executionId}/errors/export-csv`;
  }

  /** Auditoría paginada de nóminas con filtros opcionales por periodo y empleado. */
  listPayrolls(
    filters: { period?: string; employeeId?: string },
    page: number,
    size: number
  ): Observable<Page<PayrollRow>> {
    let params = new HttpParams().set('page', page).set('size', size);
    const period = filters.period?.trim();
    const employeeId = filters.employeeId?.trim();
    if (period) {
      params = params.set('period', period);
    }
    if (employeeId) {
      params = params.set('employeeId', employeeId);
    }
    return this.http
      .get<Page<PayrollRow>>(`${this.baseUrl}/payrolls`, { params })
      .pipe(catchError((err) => this.handleError(err)));
  }

  isTerminalStatus(status: BatchStatus): boolean {
    return status === 'COMPLETED' || status === 'FAILED' || status === 'STOPPED' || status === 'ABANDONED';
  }

  private handleError(error: HttpErrorResponse): Observable<never> {
    let message = `Error HTTP ${error.status}`;
    if (error.error && typeof error.error === 'object') {
      const pd = error.error as ProblemDetail;
      message = pd.detail || pd.title || message;
    } else if (typeof error.error === 'string' && error.error.trim().length > 0) {
      message = error.error;
    }
    return throwError(() => new Error(message));
  }
}
