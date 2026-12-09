import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AppComponent } from './app.component';

/**
 * Pruebas de los manejadores de la consola que no cubren los flujos principales:
 * arrastrar y soltar, errores de cada acción, descarga del informe PDF, paginación
 * y formato de duraciones con fechas incompletas o inválidas.
 */
describe('AppComponent handlers', () => {
  let component: AppComponent;
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AppComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()]
    }).compileComponents();

    http = TestBed.inject(HttpTestingController);
    component = TestBed.createComponent(AppComponent).componentInstance;
    TestBed.createComponent(AppComponent).detectChanges();
  });

  afterEach(() => http.verify());

  /** Cede el control al event loop para que los timers de RxJS emitan. */
  function nextTick(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, 0));
  }

  function job(overrides: Record<string, unknown> = {}) {
    return {
      jobExecutionId: 7,
      status: 'COMPLETED',
      executionMode: 'SEQUENTIAL',
      startTime: '2026-12-09T10:00:00',
      endTime: '2026-12-09T10:00:30',
      errorReportPath: '',
      metrics: { executionMode: 'SEQUENTIAL', insertedCount: 1, duplicateCount: 0, skippedCount: 0 },
      steps: [],
      ...overrides
    } as never;
  }

  // ---------- Duración ----------

  it('shows a dash when the job has no start time', () => {
    component['job'].set(job({ startTime: null }));
    expect(component['duration']()).toBe('—');
  });

  it('shows a dash when the start time is the literal string null', () => {
    component['job'].set(job({ startTime: 'null' }));
    expect(component['duration']()).toBe('—');
  });

  it('shows a dash when the dates cannot be parsed', () => {
    component['job'].set(job({ startTime: 'no-es-fecha' }));
    expect(component['duration']()).toBe('—');
  });

  it('measures up to now while the job has no end time', () => {
    // Hora absoluta (con Z) para que el resultado no dependa de la zona horaria del equipo
    const started = new Date(Date.now() - 5000).toISOString();
    component['job'].set(job({ startTime: started, endTime: 'null' }));
    expect(component['duration']()).toMatch(/^[45] s$/);
  });

  it('never reports a negative duration', () => {
    component['job'].set(job({ startTime: '2026-12-09T10:00:30', endTime: '2026-12-09T10:00:00' }));
    expect(component['duration']()).toBe('0 s');
  });

  it('shows a dash for an empty path basename', () => {
    expect(component['basename']('')).toBe('—');
  });

  // ---------- Arrastrar y soltar ----------

  it('highlights the drop zone while a file is dragged over it', () => {
    const event = new Event('dragover', { cancelable: true }) as DragEvent;

    component['onDragOver'](event);

    expect(event.defaultPrevented).toBeTrue();
    expect(component['dragOver']()).toBeTrue();
  });

  it('uploads the dropped file and clears the highlight', () => {
    const event = new Event('drop', { cancelable: true }) as DragEvent;
    Object.defineProperty(event, 'dataTransfer', {
      value: { files: [new File(['a,b'], 'soltado.csv')] }
    });

    component['dragOver'].set(true);
    component['onDrop'](event);

    expect(component['dragOver']()).toBeFalse();
    http.expectOne('/api/v1/datasets/upload').flush({
      fileName: 'soltado.csv', sizeBytes: 3, sha256: 'x', alreadyProcessed: false, previousJobExecutionId: null
    });
    expect(component['selectedInput']()).toBe('soltado.csv');
  });

  it('ignores a drop without files', () => {
    const event = new Event('drop', { cancelable: true }) as DragEvent;
    Object.defineProperty(event, 'dataTransfer', { value: { files: [] } });

    component['onDrop'](event);

    http.expectNone('/api/v1/datasets/upload');
  });

  it('uploads the file chosen in the file picker and resets the input', () => {
    const input = document.createElement('input');
    input.type = 'file';
    const file = new File(['a,b'], 'elegido.csv');
    Object.defineProperty(input, 'files', { value: [file] });

    component['onFilePicked']({ target: input } as unknown as Event);

    expect(input.value).toBe('');
    http.expectOne('/api/v1/datasets/upload').flush({
      fileName: 'elegido.csv', sizeBytes: 3, sha256: 'x', alreadyProcessed: false, previousJobExecutionId: null
    });
  });

  it('ignores the file picker when no file was chosen', () => {
    const input = document.createElement('input');
    input.type = 'file';

    component['onFilePicked']({ target: input } as unknown as Event);

    http.expectNone('/api/v1/datasets/upload');
  });

  // ---------- Errores de las acciones ----------

  it('shows the message when dataset generation fails', () => {
    component['generate']();

    http.expectOne((r) => r.url === '/api/v1/datasets/generate')
      .flush({ detail: 'Volumen no admitido' }, { status: 400, statusText: 'Bad Request' });

    expect(component['error']()).toBe('Volumen no admitido');
    expect(component['generating']()).toBeFalse();
  });

  it('shows the message and unlocks the button when the launch fails', () => {
    component['selectedInput'].set('x.csv');
    component['launch']();

    http.expectOne('/api/v1/jobs/payroll').flush(null, { status: 500, statusText: 'Server Error' });

    expect(component['error']()).toBe('Error HTTP 500');
    expect(component['launching']()).toBeFalse();
  });

  it('shows the message when following a job fails', async () => {
    component['viewJob'](7);

    await nextTick();
    http.expectOne('/api/v1/jobs/7').flush(null, { status: 500, statusText: 'Server Error' });

    expect(component['error']()).toBe('Error HTTP 500');
  });

  it('does not open diagnostics when there is no job', () => {
    component['openDiagnostics']();

    expect(component['diagOpen']()).toBeFalse();
    http.expectNone((r) => r.url.includes('/errors/summary'));
  });

  it('shows the message when the diagnostics summary fails', () => {
    component['job'].set(job());

    component['openDiagnostics']();
    http.expectOne((r) => r.url.includes('/errors/summary'))
      .flush(null, { status: 500, statusText: 'Server Error' });

    expect(component['error']()).toBe('Error HTTP 500');
    expect(component['diagLoading']()).toBeFalse();
  });

  it('shows the message when the history cannot be loaded', () => {
    component['loadHistory']();

    http.expectOne((r) => r.url === '/api/v1/jobs').flush(null, { status: 500, statusText: 'Server Error' });

    expect(component['error']()).toBe('Error HTTP 500');
  });

  it('shows the message when the payroll audit cannot be loaded', () => {
    component['loadPayrolls']();

    http.expectOne((r) => r.url === '/api/v1/payrolls').flush(null, { status: 500, statusText: 'Server Error' });

    expect(component['error']()).toBe('Error HTTP 500');
  });

  // ---------- Informe PDF ----------

  it('does nothing when there is no job or diagnostic to download', () => {
    component['downloadPdf']();

    http.expectNone((r) => r.url.includes('error-report'));
  });

  it('downloads the report of the diagnosed job when no monitored job exists', () => {
    spyOn(URL, 'createObjectURL').and.returnValue('blob:x');
    spyOn(URL, 'revokeObjectURL');
    spyOn(HTMLAnchorElement.prototype, 'click');
    component['diagJobId'].set(5);

    component['downloadPdf']();
    http.expectOne('/api/v1/jobs/5/error-report').flush(new Blob(['%PDF'], { type: 'application/pdf' }));

    expect(URL.createObjectURL).toHaveBeenCalled();
    expect(HTMLAnchorElement.prototype.click).toHaveBeenCalled();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:x');
  });

  it('shows the message when the report download fails', () => {
    component['job'].set(job());

    component['downloadPdf']();
    http.expectOne('/api/v1/jobs/7/error-report').flush(null, { status: 404, statusText: 'Not Found' });

    expect(component['error']()).toBe('Error HTTP 404');
  });

  // ---------- Paginación ----------

  it('navigates history pages with the next and previous controls', () => {
    component['openHistory']();
    http.expectOne((r) => r.url === '/api/v1/jobs').flush({ items: [], total: 45, page: 0, size: 20 });
    expect(component['hasNext'](component['history']())).toBeTrue();

    component['historyPage'].set(1);
    component['loadHistory']();
    http.expectOne((r) => r.url === '/api/v1/jobs').flush({ items: [], total: 45, page: 1, size: 20 });

    expect(component['historyPage']()).toBe(1);
  });

  // ---------- Anillo de métricas ----------

  it('draws no ring segments without a job', () => {
    component['job'].set(null);

    expect(component['donut']()).toEqual([]);
  });

  it('draws no ring segments when the job has no records yet', () => {
    component['job'].set(job({ metrics: { executionMode: 'SEQUENTIAL', insertedCount: 0, duplicateCount: 0, skippedCount: 0 } }));

    expect(component['donut']()).toEqual([]);
  });

  it('draws only the non-empty parts and offsets each one after the previous', () => {
    component['job'].set(job({ metrics: { executionMode: 'SEQUENTIAL', insertedCount: 30, duplicateCount: 0, skippedCount: 10 } }));

    const segments = component['donut']();

    expect(segments.map((s) => s.label)).toEqual(['Insertados', 'Omitidos']);
    expect(segments[0].offset).toBe(0);
    expect(segments[1].offset).toBeLessThan(0);
    expect(segments[0].dash.split(' ').length).toBe(2);
  });
});
