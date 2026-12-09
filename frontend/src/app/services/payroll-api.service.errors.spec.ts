import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { PayrollApiService } from './payroll-api.service';

/**
 * Pruebas de la gestión de errores del {@link PayrollApiService} y de los parámetros opcionales.
 *
 * <p>Cada error HTTP debe llegar al consumidor con un mensaje legible: se prefiere el campo
 * {@code detail} de RFC 7807, luego {@code title}, luego texto plano y, por último, el código HTTP.</p>
 */
describe('PayrollApiService errors and optional parameters', () => {
  let service: PayrollApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(PayrollApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends the file name only when it is not blank', () => {
    service.generateDataset({ format: 'CSV', count: 10, invalidRate: 0, period: '2026-12', fileName: '  mio.csv  ' })
      .subscribe();
    expect(http.expectOne((r) => r.url === '/api/v1/datasets/generate').request.params.get('fileName')).toBe('mio.csv');
  });

  it('omits the file name when it is blank', () => {
    service.generateDataset({ format: 'CSV', count: 10, invalidRate: 0, period: '2026-12', fileName: '   ' })
      .subscribe();
    expect(http.expectOne((r) => r.url === '/api/v1/datasets/generate').request.params.has('fileName')).toBeFalse();
  });

  it('reports the RFC 7807 detail message when a request fails', () => {
    let message = '';
    service.launchJob({ inputFile: 'x.csv', inputFormat: '', executionMode: 'SEQUENTIAL' })
      .subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne('/api/v1/jobs/payroll').flush(
      { title: 'Bad Request', detail: 'El fichero no existe' },
      { status: 400, statusText: 'Bad Request' }
    );

    expect(message).toBe('El fichero no existe');
  });

  it('falls back to the RFC 7807 title when there is no detail', () => {
    let message = '';
    service.getJobStatus(3).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne('/api/v1/jobs/3').flush({ title: 'No encontrado' }, { status: 404, statusText: 'Not Found' });

    expect(message).toBe('No encontrado');
  });

  it('uses the HTTP status when a JSON error body has neither detail nor title', () => {
    let message = '';
    service.listJobs(0, 20).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/jobs').flush({ otro: 'campo' }, { status: 500, statusText: 'Server Error' });

    expect(message).toBe('Error HTTP 500');
  });

  it('uses the HTTP status when the error body is empty', () => {
    let message = '';
    service.listPayrolls({}, 0, 20).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/payrolls').flush(null, { status: 503, statusText: 'Unavailable' });

    expect(message).toBe('Error HTTP 503');
  });

  it('uses a plain-text error body as the message', () => {
    let message = '';
    service.getErrorSummary(9).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/jobs/9/errors/summary')
      .flush('Servicio no disponible', { status: 500, statusText: 'Server Error' });

    expect(message).toBe('Servicio no disponible');
  });

  it('ignores a whitespace-only plain-text error body', () => {
    let message = '';
    service.getErrorSummary(9).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/jobs/9/errors/summary')
      .flush('   ', { status: 500, statusText: 'Server Error' });

    expect(message).toBe('Error HTTP 500');
  });

  it('reports upload failures', () => {
    let message = '';
    service.uploadDataset(new File(['a'], 'a.csv')).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne('/api/v1/datasets/upload').flush(null, { status: 413, statusText: 'Too Large' });

    expect(message).toBe('Error HTTP 413');
  });

  it('builds the URL of the CSV error export for a job', () => {
    expect(service.errorCsvUrl(12)).toBe('/api/v1/jobs/12/errors/export-csv');
  });

  it('sends the employee filter when it is provided', () => {
    service.listPayrolls({ employeeId: 'EMP001' }, 1, 10).subscribe();

    const req = http.expectOne((r) => r.url === '/api/v1/payrolls');
    expect(req.request.params.get('employeeId')).toBe('EMP001');
    expect(req.request.params.get('page')).toBe('1');
    req.flush({ items: [], total: 0, page: 1, size: 10 });
  });

  it('downloads the error report as a blob', () => {
    let received: Blob | undefined;
    service.downloadErrorReport(4).subscribe((blob) => (received = blob));

    const req = http.expectOne('/api/v1/jobs/4/error-report');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['%PDF'], { type: 'application/pdf' }));

    expect(received).toBeDefined();
  });

  it('reports PDF download failures', () => {
    let message = '';
    service.downloadErrorReport(4).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne('/api/v1/jobs/4/error-report').flush(null, { status: 404, statusText: 'Not Found' });

    expect(message).toBe('Error HTTP 404');
  });

  it('reports failures when launching a job', () => {
    let message = '';
    service.launchJob({ inputFile: 'x.csv', inputFormat: '', executionMode: 'PARALLEL' })
      .subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne('/api/v1/jobs/payroll').flush(null, { status: 500, statusText: 'Server Error' });

    expect(message).toBe('Error HTTP 500');
  });

  it('reports failures when generating a dataset', () => {
    let message = '';
    service.generateDataset({ format: 'JSON', count: 5, invalidRate: 0, period: '2026-12' })
      .subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/datasets/generate').flush(null, { status: 400, statusText: 'Bad Request' });

    expect(message).toBe('Error HTTP 400');
  });

  it('reports failures when listing payrolls', () => {
    let message = '';
    service.listPayrolls({}, 0, 20).subscribe({ error: (e: Error) => (message = e.message) });

    http.expectOne((r) => r.url === '/api/v1/payrolls').flush(null, { status: 500, statusText: 'Server Error' });

    expect(message).toBe('Error HTTP 500');
  });
});
