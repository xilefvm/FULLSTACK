import { CommonModule, DecimalPipe, registerLocaleData } from '@angular/common';
import localeEs from '@angular/common/locales/es';
import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import {
  ErrorSummary,
  ExecutionMode,
  GenerateDatasetResponse,
  InputFormat,
  JobHistoryRow,
  JobStatusResponse,
  LaunchJobResponse,
  Page,
  PayrollRow,
  UploadedFile
} from './models/payroll.models';
import { PayrollApiService } from './services/payroll-api.service';

// Datos de formato numérico en español (separador de miles y decimales).
registerLocaleData(localeEs);

/** Pestañas de la consola. */
type Tab = 'operations' | 'history' | 'payrolls';

/** Tono visual de un estado: se usa como atributo {@code data-tone} en los indicadores. */
type Tone = 'good' | 'bad' | 'info' | 'warn' | 'neutral';

/** Segmento del anillo de métricas de idempotencia. */
interface DonutSegment {
  label: string;
  value: number;
  tone: Tone;
  dash: string;
  offset: number;
}

/** Circunferencia del anillo en el viewBox 0 0 120 120 (radio 52). */
const RING_LENGTH = 2 * Math.PI * 52;

/**
 * Consola operativa de Nominarix.
 *
 * <p>Sube o genera ficheros CSV/JSON, lanza el job en modo {@code SEQUENTIAL} o {@code PARALLEL},
 * sigue la ejecución hasta su cierre con métricas exactas de idempotencia (insertados, duplicados
 * y omitidos), diagnostica los errores agrupados por motivo, consulta el historial persistido y
 * audita las nóminas calculadas.</p>
 *
 * <p>Estado con signals. La comunicación con el backend va siempre por {@link PayrollApiService}.
 * El seguimiento de un job se cancela al abrir otro, para no acumular suscripciones.</p>
 */
@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, DecimalPipe],
  template: `
    <div class="shell">
      <aside class="rail">
        <div class="brand">
          <span class="brand-mark" aria-hidden="true">N</span>
          <div>
            <p class="brand-name">Nominarix</p>
            <p class="brand-sub">Batch de nóminas</p>
          </div>
        </div>

        <nav class="nav" aria-label="Secciones">
          <button type="button" [class.current]="tab() === 'operations'" (click)="tab.set('operations')">
            Operaciones
          </button>
          <button type="button" [class.current]="tab() === 'history'" (click)="openHistory()">
            Historial
          </button>
          <button type="button" [class.current]="tab() === 'payrolls'" (click)="openPayrolls()">
            Nóminas
          </button>
        </nav>

        <div class="rail-foot">
          <a href="http://localhost:3000" target="_blank" rel="noopener">Panel de Grafana</a>
          <a href="http://localhost:9090" target="_blank" rel="noopener">Prometheus</a>
        </div>
      </aside>

      <div class="workspace">
        <header class="page-head">
          @switch (tab()) {
            @case ('operations') {
              <h1>Procesamiento de nóminas</h1>
              <p class="lede">Sube o genera un fichero, lánzalo en modo secuencial o paralelo y sigue la ejecución hasta el final.</p>
            }
            @case ('history') {
              <h1>Historial de ejecuciones</h1>
              <p class="lede">Cada ejecución guardada en PostgreSQL, con sus métricas de idempotencia.</p>
            }
            @case ('payrolls') {
              <h1>Auditoría de nóminas</h1>
              <p class="lede">Nóminas calculadas. El IBAN no se muestra y el NIF aparece enmascarado.</p>
            }
          }
        </header>

        @if (tab() === 'operations') {
          <div class="ops">
            <section class="column">
              <article class="panel">
                <header class="panel-head">
                  <h2>Fichero de entrada</h2>
                  <span class="muted small">CSV o JSON, máximo 100 MB</span>
                </header>

                <div
                  class="dropzone"
                  [class.is-over]="dragOver()"
                  [class.is-busy]="uploading()"
                  role="button"
                  tabindex="0"
                  (click)="fileInput.click()"
                  (keydown.enter)="fileInput.click()"
                  (dragover)="onDragOver($event)"
                  (dragleave)="dragOver.set(false)"
                  (drop)="onDrop($event)"
                >
                  <input #fileInput type="file" accept=".csv,.json" hidden (change)="onFilePicked($event)" />
                  @if (uploading()) {
                    <span class="spinner" aria-hidden="true"></span>
                    <strong>Subiendo el fichero</strong>
                  } @else {
                    <strong>Suelta un fichero aquí</strong>
                    <span class="muted">o haz clic para elegirlo en tu equipo</span>
                  }
                </div>

                @if (uploaded(); as up) {
                  <dl class="facts">
                    <dt>Archivo</dt>
                    <dd><code>{{ up.fileName }}</code></dd>
                    <dt>Tamaño</dt>
                    <dd>{{ up.sizeBytes / 1024 / 1024 | number: '1.2-2':'es-ES' }} MB</dd>
                    <dt>Huella SHA-256</dt>
                    <dd><code class="truncate">{{ up.sha256 }}</code></dd>
                  </dl>
                  @if (up.alreadyProcessed) {
                    <p class="notice notice-warn">
                      Este contenido ya se procesó en el job <strong>#{{ up.previousJobExecutionId }}</strong>.
                      Si lo lanzas otra vez, la idempotencia impide duplicar nóminas.
                    </p>
                  }
                }
              </article>

              <article class="panel">
                <header class="panel-head">
                  <h2>Dataset de prueba</h2>
                  <span class="muted small">Genera datos sintéticos para medir</span>
                </header>

                <div class="field">
                  <span class="label">Volumen de registros</span>
                  <div class="segmented segmented-tight" role="radiogroup" aria-label="Volumen">
                    @for (n of presetCounts; track n) {
                      <button type="button" role="radio" [attr.aria-checked]="genCount() === n"
                              [class.current]="genCount() === n" (click)="genCount.set(n)">
                        {{ n | number: '1.0-0':'es-ES' }}
                      </button>
                    }
                  </div>
                </div>

                <div class="row-3">
                  <label class="field">
                    <span class="label">Formato</span>
                    <select [value]="genFormat()" (change)="genFormat.set(readValue($event) === 'JSON' ? 'JSON' : 'CSV')">
                      <option value="CSV">CSV</option>
                      <option value="JSON">JSON</option>
                    </select>
                  </label>
                  <label class="field">
                    <span class="label">Periodo</span>
                    <input type="text" [value]="genPeriod()" (input)="genPeriod.set(readValue($event))" placeholder="AAAA-MM" />
                  </label>
                  <label class="field">
                    <span class="label">Errores intencionados · {{ genInvalidPct() }} %</span>
                    <input type="range" min="0" max="10" step="1" [value]="genInvalidPct()"
                           (input)="genInvalidPct.set(+readValue($event))" />
                  </label>
                </div>

                <div class="actions">
                  <button class="btn btn-secondary" type="button" [disabled]="generating()" (click)="generate()">
                    @if (generating()) { Generando el dataset… } @else { Generar dataset }
                  </button>
                </div>

                @if (generated(); as gen) {
                  <p class="muted small">
                    Listo: <code>{{ gen.filePath }}</code>
                    <button class="link" type="button" (click)="useGenerated(gen)">Usar para procesar</button>
                  </p>
                }
              </article>
            </section>

            <section class="column">
              <article class="panel panel-accent">
                <header class="panel-head">
                  <h2>Lanzar el job</h2>
                </header>

                <div class="field">
                  <span class="label">Fichero</span>
                  @if (selectedInput()) {
                    <code class="truncate block">{{ selectedInput() }}</code>
                  } @else {
                    <p class="muted">Sube o genera un fichero para habilitar el lanzamiento.</p>
                  }
                </div>

                <div class="field">
                  <span class="label">Modo de ejecución</span>
                  <div class="segmented" role="radiogroup" aria-label="Modo de ejecución">
                    <button type="button" role="radio" [attr.aria-checked]="mode() === 'SEQUENTIAL'"
                            [class.current]="mode() === 'SEQUENTIAL'" (click)="mode.set('SEQUENTIAL')">
                      <strong>Secuencial</strong>
                      <small>Un solo hilo, orden estricto</small>
                    </button>
                    <button type="button" role="radio" [attr.aria-checked]="mode() === 'PARALLEL'"
                            [class.current]="mode() === 'PARALLEL'" (click)="mode.set('PARALLEL')">
                      <strong>Paralelo</strong>
                      <small>Chunks repartidos entre hilos</small>
                    </button>
                  </div>
                </div>

                <button class="btn btn-primary btn-block" type="button" [disabled]="!canLaunch()" (click)="launch()">
                  @if (launching()) { Lanzando el job… } @else { Lanzar job }
                </button>
              </article>

              <article class="panel">
                <header class="panel-head">
                  <h2>Seguimiento</h2>
                  @if (job(); as j) {
                    <span class="status" [attr.data-tone]="tone(j.status)">
                      @if (isRunning()) { <span class="pulse" aria-hidden="true"></span> }
                      {{ j.status }}
                    </span>
                  }
                </header>

                @if (job(); as j) {
                  <p class="muted small">
                    Job <strong>#{{ j.jobExecutionId }}</strong>, modo {{ j.executionMode }}, duración {{ duration() }}
                  </p>

                  <div class="summary">
                    <figure class="ring" aria-label="Distribución de registros">
                      <svg viewBox="0 0 120 120" role="img" aria-hidden="true">
                        <circle class="ring-track" cx="60" cy="60" r="52" />
                        @for (seg of donut(); track seg.label) {
                          <circle class="ring-seg" [attr.data-tone]="seg.tone" cx="60" cy="60" r="52"
                                  [attr.stroke-dasharray]="seg.dash" [attr.stroke-dashoffset]="seg.offset" />
                        }
                      </svg>
                      <figcaption>
                        <span class="ring-value">{{ totalRead() | number: '1.0-0':'es-ES' }}</span>
                        <span class="muted small">leídos</span>
                      </figcaption>
                    </figure>

                    <ul class="legend">
                      <li data-tone="good">
                        <span>Insertados nuevos</span>
                        <strong>{{ j.metrics.insertedCount | number: '1.0-0':'es-ES' }}</strong>
                      </li>
                      <li data-tone="info">
                        <span>Duplicados ignorados</span>
                        <strong>{{ j.metrics.duplicateCount | number: '1.0-0':'es-ES' }}</strong>
                      </li>
                      <li data-tone="warn">
                        <span>Errores omitidos</span>
                        <strong>{{ j.metrics.skippedCount | number: '1.0-0':'es-ES' }}</strong>
                      </li>
                    </ul>
                  </div>

                  <div class="table-wrap">
                    <table>
                      <thead>
                        <tr><th>Step</th><th class="num">Leídos</th><th class="num">Escritos</th><th class="num">Omitidos</th><th>Estado</th></tr>
                      </thead>
                      <tbody>
                        @for (s of j.steps; track s.stepName) {
                          <tr>
                            <td><code>{{ s.stepName }}</code></td>
                            <td class="num">{{ s.readCount | number: '1.0-0':'es-ES' }}</td>
                            <td class="num">{{ s.writeCount | number: '1.0-0':'es-ES' }}</td>
                            <td class="num">{{ s.skipCount | number: '1.0-0':'es-ES' }}</td>
                            <td><span class="status" [attr.data-tone]="tone(s.status)">{{ s.status }}</span></td>
                          </tr>
                        }
                      </tbody>
                    </table>
                  </div>

                  <div class="actions">
                    <button class="btn btn-secondary" type="button" (click)="openDiagnostics()"
                            [disabled]="j.metrics.skippedCount === 0 && !isTerminal(j.status)">
                      Ver diagnóstico de errores
                    </button>
                    <button class="btn btn-ghost" type="button" (click)="downloadPdf()">Descargar informe PDF</button>
                  </div>
                } @else {
                  <div class="empty">
                    <strong>No hay ningún job en seguimiento</strong>
                    <p class="muted">Lanza uno desde el panel de la izquierda o ábrelo desde el historial.</p>
                  </div>
                }
              </article>
            </section>
          </div>
        }

        @if (tab() === 'history') {
          <article class="panel">
            <header class="panel-head">
              <h2>Ejecuciones</h2>
              <span class="muted small">{{ history()?.total ?? 0 }} en total</span>
            </header>
            <div class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Job</th><th>Estado</th><th>Fichero</th><th>Modo</th>
                    <th class="num">Leídos</th><th class="num">Insertados</th><th class="num">Duplicados</th>
                    <th class="num">Omitidos</th><th>Inicio</th><th></th>
                  </tr>
                </thead>
                <tbody>
                  @for (h of history()?.items ?? []; track h.job_execution_id) {
                    <tr>
                      <td><strong>#{{ h.job_execution_id }}</strong></td>
                      <td><span class="status" [attr.data-tone]="tone(h.status)">{{ h.status }}</span></td>
                      <td class="truncate-cell"><code>{{ basename(h.input_file) }}</code></td>
                      <td>{{ h.execution_mode }}</td>
                      <td class="num">{{ h.read_count | number: '1.0-0':'es-ES' }}</td>
                      <td class="num">{{ h.inserted_count | number: '1.0-0':'es-ES' }}</td>
                      <td class="num">{{ h.duplicate_count | number: '1.0-0':'es-ES' }}</td>
                      <td class="num">{{ h.skipped_count | number: '1.0-0':'es-ES' }}</td>
                      <td class="muted small">{{ fmtDate(h.start_time) }}</td>
                      <td><button class="link" type="button" (click)="viewJob(h.job_execution_id)">Abrir</button></td>
                    </tr>
                  } @empty {
                    <tr>
                      <td colspan="10" class="empty-cell">
                        <strong>Aún no hay ejecuciones</strong>
                        <span class="muted">Lanza tu primer job desde Operaciones.</span>
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
            <nav class="pager" aria-label="Paginación del historial">
              <button class="btn btn-ghost" type="button" [disabled]="historyPage() === 0"
                      (click)="historyPage.set(historyPage() - 1); loadHistory()">Anterior</button>
              <span class="muted small">Página {{ historyPage() + 1 }}</span>
              <button class="btn btn-ghost" type="button" [disabled]="!hasNext(history())"
                      (click)="historyPage.set(historyPage() + 1); loadHistory()">Siguiente</button>
            </nav>
          </article>
        }

        @if (tab() === 'payrolls') {
          <article class="panel">
            <header class="panel-head">
              <h2>Nóminas calculadas</h2>
              <span class="muted small">{{ payrolls()?.total ?? 0 }} registros</span>
            </header>
            <form class="filters" (submit)="$event.preventDefault(); payPage.set(0); loadPayrolls()">
              <label class="field">
                <span class="label">Periodo</span>
                <input type="text" placeholder="AAAA-MM" [value]="payPeriod()" (input)="payPeriod.set(readValue($event))" />
              </label>
              <label class="field">
                <span class="label">Empleado</span>
                <input type="text" placeholder="EMP000001" [value]="payEmployee()" (input)="payEmployee.set(readValue($event))" />
              </label>
              <button class="btn btn-primary" type="submit">Buscar</button>
            </form>
            <div class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>Empleado</th><th>NIF</th><th>Nombre</th><th>Periodo</th><th>Contrato</th>
                    <th class="num">Bruto</th><th class="num">IRPF</th><th class="num">SS trab.</th>
                    <th class="num">Neto</th><th>Job</th>
                  </tr>
                </thead>
                <tbody>
                  @for (p of payrolls()?.items ?? []; track p.id) {
                    <tr>
                      <td><code>{{ p.employee_id }}</code></td>
                      <td><code>{{ p.tax_id }}</code></td>
                      <td>{{ p.full_name }}</td>
                      <td>{{ p.payroll_period }}</td>
                      <td>{{ p.contract_type }}</td>
                      <td class="num">{{ p.gross_salary | number: '1.2-2':'es-ES' }} €</td>
                      <td class="num">{{ p.irpf_amount | number: '1.2-2':'es-ES' }} €</td>
                      <td class="num">{{ p.ss_employee_amount | number: '1.2-2':'es-ES' }} €</td>
                      <td class="num strong">{{ p.net_salary | number: '1.2-2':'es-ES' }} €</td>
                      <td>#{{ p.job_execution_id }}</td>
                    </tr>
                  } @empty {
                    <tr>
                      <td colspan="10" class="empty-cell">
                        <strong>Ninguna nómina coincide</strong>
                        <span class="muted">Cambia el periodo o el empleado del filtro.</span>
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
            <nav class="pager" aria-label="Paginación de nóminas">
              <button class="btn btn-ghost" type="button" [disabled]="payPage() === 0"
                      (click)="payPage.set(payPage() - 1); loadPayrolls()">Anterior</button>
              <span class="muted small">Página {{ payPage() + 1 }}</span>
              <button class="btn btn-ghost" type="button" [disabled]="!hasNext(payrolls())"
                      (click)="payPage.set(payPage() + 1); loadPayrolls()">Siguiente</button>
            </nav>
          </article>
        }
      </div>

      @if (notice(); as msg) {
        <div class="toast toast-ok" role="status">
          <span>{{ msg }}</span>
          <button class="toast-close" type="button" aria-label="Cerrar aviso" (click)="notice.set(null)">Cerrar</button>
        </div>
      }

      @if (error(); as msg) {
        <div class="toast toast-error" role="alert">
          <span>{{ msg }}</span>
          <button class="toast-close" type="button" aria-label="Cerrar error" (click)="error.set(null)">Cerrar</button>
        </div>
      }

      @if (diagOpen()) {
        <div class="overlay" (click)="closeDiagnostics()">
          <div class="modal" role="dialog" aria-modal="true" aria-labelledby="diag-title" (click)="$event.stopPropagation()">
            <header class="panel-head">
              <div>
                <h2 id="diag-title">Diagnóstico del job #{{ diagJobId() }}</h2>
                <p class="muted small">Errores agrupados por motivo, con una muestra de cada uno.</p>
              </div>
              <button class="btn btn-ghost" type="button" (click)="closeDiagnostics()">Cerrar</button>
            </header>

            @if (diagLoading()) {
              <div class="empty"><span class="spinner" aria-hidden="true"></span><p class="muted">Leyendo los errores…</p></div>
            } @else { @if (diag(); as d) {
              @if (d.totalErrors === 0) {
                <p class="notice notice-good">Esta ejecución no registró errores.</p>
              } @else {
                <p class="muted small">
                  {{ d.totalErrors | number: '1.0-0':'es-ES' }} registros fallidos. Corrígelos en el CSV y vuelve a procesarlos.
                </p>
                @for (g of d.groups; track g.errorCode) {
                  <section class="group">
                    <div class="group-head">
                      <code class="code">{{ g.errorCode }}</code>
                      <strong>{{ g.count | number: '1.0-0':'es-ES' }}</strong>
                      <div class="meter" aria-hidden="true"><span [style.width.%]="(g.count / d.totalErrors) * 100"></span></div>
                    </div>
                    <ul class="samples">
                      @for (s of g.samples; track $index) {
                        <li>
                          <span class="muted">Línea {{ s.line_number ?? '—' }}</span>
                          @if (s.employee_id) { <code>{{ s.employee_id }}</code> }
                          <span>{{ s.error_message }}</span>
                        </li>
                      }
                    </ul>
                  </section>
                }
              }
            } }

            <footer class="modal-foot">
              <a class="btn btn-secondary" [href]="api.errorCsvUrl(diagJobId()!)" download>Descargar CSV para reproceso</a>
              <button class="btn btn-ghost" type="button" (click)="downloadPdf()">Descargar informe PDF</button>
            </footer>
          </div>
        </div>
      }
    </div>
  `
})
export class AppComponent implements OnDestroy {
  protected readonly api = inject(PayrollApiService);

  /** Volúmenes rápidos para el generador de datasets. */
  protected readonly presetCounts = [10_000, 50_000, 100_000];

  private pollSub?: Subscription;

  protected readonly tab = signal<Tab>('operations');
  /** Aviso de error; se muestra como notificación y se cierra manualmente. */
  protected readonly error = signal<string | null>(null);
  /** Aviso de éxito (subida, lanzamiento). */
  protected readonly notice = signal<string | null>(null);

  // Entrada
  protected readonly dragOver = signal(false);
  protected readonly uploading = signal(false);
  protected readonly uploaded = signal<UploadedFile | null>(null);
  protected readonly selectedInput = signal('');
  protected readonly mode = signal<ExecutionMode>('SEQUENTIAL');

  // Generador
  protected readonly genCount = signal(100_000);
  protected readonly genFormat = signal<InputFormat>('CSV');
  protected readonly genPeriod = signal('2026-12');
  protected readonly genInvalidPct = signal(3);
  protected readonly generating = signal(false);
  protected readonly generated = signal<GenerateDatasetResponse | null>(null);

  // Ejecución
  protected readonly launching = signal(false);
  protected readonly job = signal<JobStatusResponse | null>(null);

  // Historial, nóminas y diagnóstico
  protected readonly history = signal<Page<JobHistoryRow> | null>(null);
  protected readonly historyPage = signal(0);
  protected readonly payrolls = signal<Page<PayrollRow> | null>(null);
  protected readonly payPage = signal(0);
  protected readonly payPeriod = signal('');
  protected readonly payEmployee = signal('');
  protected readonly diagOpen = signal(false);
  protected readonly diagLoading = signal(false);
  protected readonly diag = signal<ErrorSummary | null>(null);
  protected readonly diagJobId = signal<number | null>(null);

  protected readonly isRunning = computed(() => {
    const j = this.job();
    return !!j && !this.api.isTerminalStatus(j.status);
  });

  protected readonly canLaunch = computed(() =>
    !!this.selectedInput() && !this.launching() && !this.isRunning()
  );

  /** Total de registros leídos por los steps de procesamiento. */
  protected readonly totalRead = computed(() =>
    (this.job()?.steps ?? [])
      .filter((s) => s.stepName.startsWith('processPayrollStep'))
      .reduce((acc, s) => acc + s.readCount, 0)
  );

  /**
   * Segmentos del anillo: insertados, duplicados y omitidos sobre la circunferencia.
   * Los tramos sin registros no se dibujan.
   */
  protected readonly donut = computed<DonutSegment[]>(() => {
    const m = this.job()?.metrics;
    if (!m) {
      return [];
    }
    const parts: Array<{ label: string; value: number; tone: Tone }> = [
      { label: 'Insertados', value: m.insertedCount, tone: 'good' },
      { label: 'Duplicados', value: m.duplicateCount, tone: 'info' },
      { label: 'Omitidos', value: m.skippedCount, tone: 'warn' }
    ];
    const total = parts.reduce((acc, p) => acc + p.value, 0);
    if (total === 0) {
      return [];
    }
    let offset = 0;
    return parts
      .filter((p) => p.value > 0)
      .map((p) => {
        const length = (p.value / total) * RING_LENGTH;
        const segment: DonutSegment = {
          label: p.label,
          value: p.value,
          tone: p.tone,
          dash: `${length} ${RING_LENGTH - length}`,
          offset: -offset
        };
        offset += length;
        return segment;
      });
  });

  protected readonly duration = computed(() => {
    const j = this.job();
    if (!j || !j.startTime || j.startTime === 'null') {
      return '—';
    }
    const start = new Date(j.startTime).getTime();
    const end = j.endTime && j.endTime !== 'null' ? new Date(j.endTime).getTime() : Date.now();
    if (Number.isNaN(start) || Number.isNaN(end)) {
      return '—';
    }
    const sec = Math.max(0, Math.round((end - start) / 1000));
    return sec >= 60 ? `${Math.floor(sec / 60)} min ${sec % 60} s` : `${sec} s`;
  });

  ngOnDestroy(): void {
    this.pollSub?.unsubscribe();
  }

  // ---------- Entrada ----------

  protected onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.dragOver.set(true);
  }

  protected onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragOver.set(false);
    const file = event.dataTransfer?.files?.[0];
    if (file) {
      this.upload(file);
    }
  }

  protected onFilePicked(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (file) {
      this.upload(file);
    }
    input.value = '';
  }

  private upload(file: File): void {
    const lower = file.name.toLowerCase();
    if (!lower.endsWith('.csv') && !lower.endsWith('.json')) {
      this.error.set('Formato no admitido. Elige un fichero .csv o .json.');
      return;
    }
    this.error.set(null);
    this.uploading.set(true);
    this.api.uploadDataset(file).subscribe({
      next: (res) => {
        this.uploaded.set(res);
        this.selectedInput.set(res.fileName);
        this.uploading.set(false);
        this.notice.set(`Fichero listo para procesar: ${res.fileName}`);
      },
      error: (e: Error) => {
        this.error.set(e.message);
        this.uploading.set(false);
      }
    });
  }

  // ---------- Generador ----------

  protected generate(): void {
    this.error.set(null);
    this.generating.set(true);
    this.api.generateDataset({
      format: this.genFormat(),
      count: this.genCount(),
      invalidRate: this.genInvalidPct() / 100,
      period: this.genPeriod()
    }).subscribe({
      next: (res) => {
        this.generated.set(res);
        this.generating.set(false);
        this.notice.set(`Dataset generado con ${res.records.toLocaleString('es-ES')} registros.`);
      },
      error: (e: Error) => {
        this.error.set(e.message);
        this.generating.set(false);
      }
    });
  }

  protected useGenerated(gen: GenerateDatasetResponse): void {
    this.uploaded.set(null);
    this.selectedInput.set(gen.filePath);
  }

  // ---------- Lanzamiento y seguimiento ----------

  protected launch(): void {
    this.error.set(null);
    this.launching.set(true);
    this.api.launchJob({
      inputFile: this.selectedInput(),
      inputFormat: '',
      executionMode: this.mode()
    }).subscribe({
      next: (res: LaunchJobResponse) => {
        this.launching.set(false);
        this.notice.set(`Job #${res.jobExecutionId} lanzado en modo ${res.executionMode.toLowerCase()}.`);
        this.monitor(res.jobExecutionId);
      },
      error: (e: Error) => {
        this.error.set(e.message);
        this.launching.set(false);
      }
    });
  }

  /** Cambia el foco del monitor a una ejecución y la sigue hasta un estado terminal. */
  protected monitor(executionId: number): void {
    this.pollSub?.unsubscribe();
    this.tab.set('operations');
    this.pollSub = this.api.pollJobStatus(executionId).subscribe({
      next: (status) => this.job.set(status),
      error: (e: Error) => this.error.set(e.message)
    });
  }

  protected viewJob(executionId: number): void {
    this.monitor(executionId);
  }

  protected openDiagnostics(): void {
    const j = this.job();
    if (!j) {
      return;
    }
    this.diagJobId.set(j.jobExecutionId);
    this.diag.set(null);
    this.diagLoading.set(true);
    this.diagOpen.set(true);
    this.api.getErrorSummary(j.jobExecutionId).subscribe({
      next: (sum) => {
        this.diag.set(sum);
        this.diagLoading.set(false);
      },
      error: (e: Error) => {
        this.error.set(e.message);
        this.diagLoading.set(false);
      }
    });
  }

  protected closeDiagnostics(): void {
    this.diagOpen.set(false);
  }

  protected downloadPdf(): void {
    const id = this.job()?.jobExecutionId ?? this.diagJobId();
    if (id == null) {
      return;
    }
    this.api.downloadErrorReport(id).subscribe({
      next: (blob) => this.saveBlob(blob, `informe-errores-job-${id}.pdf`),
      error: (e: Error) => this.error.set(e.message)
    });
  }

  // ---------- Historial y nóminas ----------

  protected openHistory(): void {
    this.tab.set('history');
    this.loadHistory();
  }

  protected openPayrolls(): void {
    this.tab.set('payrolls');
    this.loadPayrolls();
  }

  protected loadHistory(): void {
    this.api.listJobs(this.historyPage(), 20).subscribe({
      next: (page) => this.history.set(page),
      error: (e: Error) => this.error.set(e.message)
    });
  }

  protected loadPayrolls(): void {
    this.api.listPayrolls(
      { period: this.payPeriod().trim() || undefined, employeeId: this.payEmployee().trim() || undefined },
      this.payPage(),
      20
    ).subscribe({
      next: (page) => this.payrolls.set(page),
      error: (e: Error) => this.error.set(e.message)
    });
  }

  protected hasNext(page: Page<unknown> | null): boolean {
    if (!page) {
      return false;
    }
    return (page.page + 1) * page.size < page.total;
  }

  // ---------- Presentación ----------

  protected readValue(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected pct(part: number): number {
    const total = this.totalRead();
    return total > 0 ? Math.min(100, (part / total) * 100) : 0;
  }

  protected tone(status: string): Tone {
    switch (status) {
      case 'COMPLETED': return 'good';
      case 'FAILED':
      case 'ABANDONED': return 'bad';
      case 'STARTED':
      case 'STARTING': return 'info';
      case 'STOPPED':
      case 'STOPPING': return 'warn';
      default: return 'neutral';
    }
  }

  protected isTerminal(status: string): boolean {
    return this.api.isTerminalStatus(status as JobStatusResponse['status']);
  }

  protected basename(path: string | null): string {
    // Elimina todo hasta el último separador (\ o /); sin ramas inalcanzables.
    return path ? path.replace(/^.*[\\/]/, '') : '—';
  }

  protected fmtDate(value: string | null): string {
    return value ? value.replace('T', ' ').slice(0, 19) : '—';
  }

  private saveBlob(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    a.click();
    URL.revokeObjectURL(url);
  }
}
