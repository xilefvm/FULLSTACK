import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { PayrollApiService } from './payroll-api.service';

describe('PayrollApiService', () => {
  let service: PayrollApiService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(PayrollApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should call POST /api/v1/datasets/generate with query params', () => {
    service.generateDataset({
      format: 'CSV',
      count: 10000,
      invalidRate: 0.03,
      period: '2026-12'
    }).subscribe((res) => {
      expect(res.records).toBe(10000);
      expect(res.format).toBe('CSV');
    });

    const req = httpMock.expectOne((r) => r.url === '/api/v1/datasets/generate');
    expect(req.request.method).toBe('POST');
    expect(req.request.params.get('count')).toBe('10000');
    expect(req.request.params.get('format')).toBe('CSV');
    req.flush({ filePath: './data/input/payroll-10000.csv', format: 'CSV', records: 10000, invalidRate: 0.03 });
  });

  it('should call POST /api/v1/jobs/payroll and return jobExecutionId', () => {
    service.launchJob({ inputFile: 'payroll-10000.csv', inputFormat: 'CSV', executionMode: 'SEQUENTIAL' }).subscribe((res) => {
      expect(res.jobExecutionId).toBe(42);
      expect(res.status).toBe('STARTED');
    });

    const req = httpMock.expectOne('/api/v1/jobs/payroll');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ inputFile: 'payroll-10000.csv', inputFormat: 'CSV', executionMode: 'SEQUENTIAL' });
    req.flush({ jobExecutionId: 42, status: 'STARTED', errorReportUrl: '/api/v1/jobs/42/error-report' });
  });

  it('keeps a slow status request alive across polling ticks', fakeAsync(() => {
    const statuses: string[] = [];
    service.pollJobStatus(42, 1000).subscribe((response) => statuses.push(response.status));

    tick(0);
    const first = httpMock.expectOne('/api/v1/jobs/42');
    tick(2000);
    expect(first.cancelled).toBeFalse();
    httpMock.expectNone('/api/v1/jobs/42');
    first.flush({ status: 'STARTED' });

    tick(1000);
    httpMock.expectOne('/api/v1/jobs/42').flush({ status: 'COMPLETED' });
    tick(2000);
    httpMock.expectNone('/api/v1/jobs/42');
    expect(statuses).toEqual(['STARTED', 'COMPLETED']);
  }));

  it('should normalize ProblemDetail RFC 7807 errors', () => {
    service.launchJob({ inputFile: '../secret.csv', inputFormat: 'CSV', executionMode: 'SEQUENTIAL' }).subscribe({
      next: () => fail('Expected error'),
      error: (err: Error) => {
        expect(err.message).toContain('Acceso denegado');
      }
    });

    const req = httpMock.expectOne('/api/v1/jobs/payroll');
    req.flush({ title: 'Bad Request', status: 400, detail: 'Acceso denegado: ruta inválida' }, { status: 400, statusText: 'Bad Request' });
  });

  it('uploads a dataset as multipart form data', () => {
    const file = new File(['id,name'], 'nominas.csv', { type: 'text/csv' });
    service.uploadDataset(file).subscribe((res) => {
      expect(res.fileName).toBe('20261209-120000-nominas.csv');
      expect(res.alreadyProcessed).toBeTrue();
      expect(res.previousJobExecutionId).toBe(7);
    });

    const req = httpMock.expectOne('/api/v1/datasets/upload');
    expect(req.request.method).toBe('POST');
    expect(req.request.body instanceof FormData).toBeTrue();
    req.flush({
      fileName: '20261209-120000-nominas.csv',
      sizeBytes: 8,
      sha256: 'abc',
      alreadyProcessed: true,
      previousJobExecutionId: 7
    });
  });

  it('lists the persisted job history with pagination params', () => {
    service.listJobs(2, 20).subscribe((page) => {
      expect(page.total).toBe(41);
    });
    const req = httpMock.expectOne((r) => r.url === '/api/v1/jobs');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ items: [], total: 41, page: 2, size: 20 });
  });

  it('sends only the payroll filters that are set', () => {
    service.listPayrolls({ period: '2026-12' }, 0, 20).subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/v1/payrolls');
    expect(req.request.params.get('period')).toBe('2026-12');
    expect(req.request.params.has('employeeId')).toBeFalse();
    req.flush({ items: [], total: 0, page: 0, size: 20 });
  });
});
