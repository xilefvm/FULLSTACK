import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AppComponent } from './app.component';

/**
 * Tests de la consola operativa.
 *
 * <p>Cubren las funciones de presentación, las reglas de validación del navegador y los flujos
 * principales (generar, subir, lanzar, historial, nóminas y diagnóstico). Las peticiones HTTP se
 * resuelven con {@link HttpTestingController}, de modo que no hay red ni backend real.</p>
 *
 * <p>Los métodos {@code protected} se invocan con notación de corchetes, que TypeScript permite
 * en tests sin exponerlos en la API pública.</p>
 */
describe('AppComponent', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<AppComponent>>;
  let component: AppComponent;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AppComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()]
    }).compileComponents();

    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AppComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    // Ningún test debe dejar peticiones HTTP sin resolver
    http.verify();
  });

  /** Cede el control al event loop para que los timers de RxJS emitan antes de seguir. */
  function nextTick(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, 0));
  }

  /** Estado de job completado reutilizable en varios tests. */
  function completedJob(id: number) {
    return {
      jobExecutionId: id,
      status: 'COMPLETED' as const,
      executionMode: 'SEQUENTIAL' as const,
      startTime: '2026-12-09T10:00:00',
      endTime: '2026-12-09T10:00:30',
      errorReportPath: '',
      metrics: { executionMode: 'SEQUENTIAL' as const, insertedCount: 50, duplicateCount: 25, skippedCount: 25 },
      steps: [
        { stepName: 'processPayrollStepSequential', readCount: 100, writeCount: 75, skipCount: 25, status: 'COMPLETED' as const }
      ]
    };
  }

  // ---------- Estado inicial y presentación ----------

  it('starts on the operations tab with no job selected', () => {
    expect(component['tab']()).toBe('operations');
    expect(component['job']()).toBeNull();
    expect(component['canLaunch']()).toBeFalse();
  });

  it('maps batch statuses to visual tones', () => {
    expect(component['tone']('COMPLETED')).toBe('good');
    expect(component['tone']('FAILED')).toBe('bad');
    expect(component['tone']('ABANDONED')).toBe('bad');
    expect(component['tone']('STARTED')).toBe('info');
    expect(component['tone']('STOPPED')).toBe('warn');
    expect(component['tone']('UNKNOWN')).toBe('neutral');
  });

  it('treats only the final batch statuses as terminal', () => {
    expect(component['isTerminal']('COMPLETED')).toBeTrue();
    expect(component['isTerminal']('FAILED')).toBeTrue();
    expect(component['isTerminal']('STARTED')).toBeFalse();
  });

  it('returns only the file name from a Windows or Unix path', () => {
    expect(component['basename']('C:\\datos\\nominas.csv')).toBe('nominas.csv');
    expect(component['basename']('/var/data/nominas.json')).toBe('nominas.json');
    expect(component['basename'](null)).toBe('—');
  });

  it('formats ISO timestamps without the time zone suffix', () => {
    expect(component['fmtDate']('2026-12-09T10:00:00.123')).toBe('2026-12-09 10:00:00');
    expect(component['fmtDate'](null)).toBe('—');
  });

  it('computes percentages against the total records read', () => {
    component['job'].set(completedJob(1));

    expect(component['totalRead']()).toBe(100);
    expect(component['pct'](50)).toBe(50);
    expect(component['pct'](0)).toBe(0);
  });

  it('returns zero percent when nothing has been read yet', () => {
    expect(component['pct'](10)).toBe(0);
  });

  it('computes the job duration in seconds and minutes', () => {
    component['job'].set(completedJob(1));
    expect(component['duration']()).toBe('30 s');

    component['job'].set({ ...completedJob(1), endTime: '2026-12-09T10:02:05' });
    expect(component['duration']()).toBe('2 min 5 s');
  });

  it('knows when a paged result has a next page', () => {
    expect(component['hasNext'](null)).toBeFalse();
    expect(component['hasNext']({ items: [], total: 45, page: 0, size: 20 })).toBeTrue();
    expect(component['hasNext']({ items: [], total: 40, page: 1, size: 20 })).toBeFalse();
  });

  it('reads the value of an input event', () => {
    const input = document.createElement('input');
    input.value = '2026-12';

    expect(component['readValue']({ target: input } as unknown as Event)).toBe('2026-12');
  });

  // ---------- Entrada de ficheros ----------

  it('rejects files that are not CSV or JSON before uploading them', () => {
    const txt = new File(['hola'], 'notas.txt', { type: 'text/plain' });

    component['upload'](txt);

    expect(component['error']()).toContain('.csv');
    expect(component['uploading']()).toBeFalse();
    http.expectNone('/api/v1/datasets/upload');
  });

  it('uploads a CSV and selects it for processing', () => {
    const csv = new File(['a,b'], 'nominas.csv', { type: 'text/csv' });

    component['upload'](csv);
    expect(component['uploading']()).toBeTrue();

    http.expectOne('/api/v1/datasets/upload').flush({
      fileName: '20261209-100000-nominas.csv',
      sizeBytes: 3,
      sha256: 'abc',
      alreadyProcessed: true,
      previousJobExecutionId: 7
    });

    expect(component['uploaded']()?.fileName).toBe('20261209-100000-nominas.csv');
    expect(component['selectedInput']()).toBe('20261209-100000-nominas.csv');
    expect(component['uploading']()).toBeFalse();
  });

  it('shows the upload error message when the server rejects the file', () => {
    const csv = new File(['a,b'], 'grande.csv', { type: 'text/csv' });

    component['upload'](csv);
    http.expectOne('/api/v1/datasets/upload').flush(
      { title: 'Bad Request', detail: 'El fichero supera el tamaño máximo de 100 MB' },
      { status: 400, statusText: 'Bad Request' }
    );

    expect(component['error']()).toBe('El fichero supera el tamaño máximo de 100 MB');
    expect(component['uploading']()).toBeFalse();
  });

  // ---------- Generador de datasets ----------

  it('generates a dataset and lets the operator use it for processing', () => {
    component['generate']();
    http.expectOne((r) => r.url === '/api/v1/datasets/generate').flush({
      filePath: 'C:/data/input/payroll-100000.csv',
      format: 'CSV',
      records: 100000,
      invalidRate: 0.03
    });

    expect(component['generated']()?.records).toBe(100000);

    component['useGenerated'](component['generated']()!);
    expect(component['selectedInput']()).toBe('C:/data/input/payroll-100000.csv');
  });

  // ---------- Lanzamiento y monitor ----------

  it('launches the selected file in the chosen mode and follows it to completion', async () => {
    component['selectedInput'].set('nominas.csv');
    component['mode'].set('PARALLEL');
    expect(component['canLaunch']()).toBeTrue();

    component['launch']();
    const launch = http.expectOne('/api/v1/jobs/payroll');
    expect(launch.request.body).toEqual({ inputFile: 'nominas.csv', inputFormat: '', executionMode: 'PARALLEL' });
    launch.flush({
      jobExecutionId: 42,
      status: 'COMPLETED',
      executionMode: 'PARALLEL',
      sha256: 'abc',
      alreadyProcessed: false,
      previousJobExecutionId: null,
      errorReportUrl: '/api/v1/jobs/42/error-report'
    });

    // El polling arranca con timer(0), que emite en el siguiente turno del event loop
    await nextTick();
    http.expectOne('/api/v1/jobs/42').flush(completedJob(42));

    expect(component['job']()?.jobExecutionId).toBe(42);
    expect(component['tab']()).toBe('operations');
    expect(component['isRunning']()).toBeFalse();
  });

  it('keeps the launch button disabled while a job is running', () => {
    component['selectedInput'].set('nominas.csv');
    component['job'].set({ ...completedJob(3), status: 'STARTED' });

    expect(component['isRunning']()).toBeTrue();
    expect(component['canLaunch']()).toBeFalse();
  });

  it('loads the error summary of the monitored job into the diagnostics modal', () => {
    component['job'].set(completedJob(8));

    component['openDiagnostics']();
    expect(component['diagOpen']()).toBeTrue();
    expect(component['diagLoading']()).toBeTrue();

    http.expectOne('/api/v1/jobs/8/errors/summary?samples=3').flush({
      jobExecutionId: 8,
      totalErrors: 2,
      groups: [{ errorCode: 'INVALID_IBAN', count: 2, samples: [] }]
    });

    expect(component['diag']()?.totalErrors).toBe(2);
    expect(component['diagLoading']()).toBeFalse();

    component['closeDiagnostics']();
    expect(component['diagOpen']()).toBeFalse();
  });

  // ---------- Historial y auditoría ----------

  it('opens the persisted job history from the backend', () => {
    component['openHistory']();
    expect(component['tab']()).toBe('history');

    http.expectOne((r) => r.url === '/api/v1/jobs').flush({
      items: [],
      total: 0,
      page: 0,
      size: 20
    });

    expect(component['history']()?.total).toBe(0);
  });

  it('queries payroll audits with only the filters that were filled in', () => {
    component['openPayrolls']();
    expect(component['tab']()).toBe('payrolls');
    http.expectOne((r) => r.url === '/api/v1/payrolls').flush({ items: [], total: 0, page: 0, size: 20 });

    component['payPeriod'].set('2026-12');
    component['payEmployee'].set('   ');
    component['loadPayrolls']();

    const req = http.expectOne((r) => r.url === '/api/v1/payrolls');
    expect(req.request.params.get('period')).toBe('2026-12');
    expect(req.request.params.has('employeeId')).toBeFalse();
    req.flush({ items: [], total: 0, page: 0, size: 20 });
  });

  it('opens a job from the history table in the monitor', async () => {
    component['viewJob'](15);

    await nextTick();
    http.expectOne('/api/v1/jobs/15').flush(completedJob(15));

    expect(component['job']()?.jobExecutionId).toBe(15);
    expect(component['tab']()).toBe('operations');
  });
});
