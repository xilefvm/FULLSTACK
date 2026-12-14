import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Component, DestroyRef, WritableSignal, computed, inject, linkedSignal, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { parseObject, draftFromCsv, draftFromJsonl, readText } from './draft';
import { translate } from './messages';

type Format = 'CSV' | 'JSONL' | 'JSON' | 'XML' | 'XLSX' | 'XLS' | 'FIXED_WIDTH';
const formats: Format[] = ['CSV', 'JSONL', 'JSON', 'XML', 'XLSX', 'XLS', 'FIXED_WIDTH'];
/** Extensions that select a format; .txt is ambiguous (CSV or fixed width), so it keeps the current choice. */
const formatByExtension: Record<string, Format> = {
  csv: 'CSV', jsonl: 'JSONL', json: 'JSON', xml: 'XML', xlsx: 'XLSX', xls: 'XLS', dat: 'FIXED_WIDTH',
};

/** Formats whose columns cannot be inferred from the first rows of the file. */
function draftUnsupported(format: Format): string {
  if (format === 'FIXED_WIDTH') return 'Para ancho fijo define las columnas y sus posiciones en «Esquemas versionados».';
  if (format === 'XLSX' || format === 'XLS') return 'Para Excel, guarda la hoja como CSV o define las columnas en «Esquemas versionados».';
  return 'Para este formato define las columnas en «Esquemas versionados».';
}
type State = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
interface Run {
  id: string;
  submittedAt: string;
  state: State;
  format: Format;
  schemaName: string;
  schemaVersion: number;
  totalRows: number | null;
  invalidRows: number | null;
  error: string | null;
  recordsExpiresAt?: string | null;
  parentRunId?: string | null;
  ignoredColumns?: string[];
}
interface Issue {
  row: number;
  index: number;
  column: string;
  code: string;
  suggestion?: {action: string; candidates: string[]; relatedRow: number | null} | null;
}
interface SchemaVersion {
  name: string;
  version: number;
}
interface Edit {
  row: number;
  column: string;
  value: string;
}
interface Me {
  username: string;
  roles: string[];
}
interface Message {
  text: string;
  error: boolean;
}
const labels: Record<State, string> = {
  QUEUED: 'En cola', RUNNING: 'Procesando', COMPLETED: 'Completada', FAILED: 'Fallida',
};
const demoSchema = {
  delimiter: ',',
  columns: [
    {name: 'id', type: 'INTEGER', required: true},
    {name: 'name', type: 'STRING', required: true, maxLength: 80},
    {name: 'country', type: 'STRING', required: true, allowedValues: ['ES', 'PT']},
    {name: 'registered', type: 'DATE'},
  ],
};
const demoCsv = 'id,name,country,registered\n1,Ana,ES,2026-10-01\nx,"Pérez, Luis",FR,2026-02-30\n3,,PT,\n4,María,PT,2026-11-23\n';
const emptyMessage: Message = {text: '', error: false};

@Component({
  selector: 'dataclean-app',
  templateUrl: './dashboard.html',
})
export class Dashboard {
  private readonly http = inject(HttpClient);
  private timer?: ReturnType<typeof setTimeout>;
  private lookupToken = 0;
  private historyToken = 0;

  readonly schemaPattern = String.raw`[A-Za-z][A-Za-z0-9_\-]{0,63}`;
  readonly definition = signal(JSON.stringify(demoSchema, null, 2));
  /** Text currently in the JSON editor, including unsaved typing. */
  readonly definitionText = linkedSignal(() => this.definition());
  readonly definitionObject = computed(() => parseObject(this.definitionText()));
  readonly definitionValid = computed(() => this.definitionObject() !== null);
  readonly ignoreExtra = computed(() => this.definitionObject()?.['ignoreExtraColumns'] === true);
  readonly format = signal<Format>('CSV');
  readonly fileName = signal('');
  readonly uploadName = signal('customers');
  readonly uploadVersion = signal('1');
  readonly schemaFormName = signal('customers');
  readonly schemaFormVersion = signal('1');
  private selectedFile: File | null = null;
  readonly uploadBusy = signal(false);
  readonly schemaBusy = signal(false);
  readonly uploadMessage = signal(emptyMessage);
  readonly schemaMessage = signal(emptyMessage);
  readonly run = signal<Run | null>(null);
  readonly runId = signal('');
  readonly runError = signal('');
  readonly issues = signal<Issue[] | null>(null);
  readonly issueError = signal('');
  readonly edits = signal<Edit[]>([]);
  readonly correctionBusy = signal(false);
  readonly correctionMessage = signal(emptyMessage);
  readonly original = signal<Run | null>(null);
  readonly visual = signal<Record<string, unknown>[] | null>(null);
  /** Cross-column rules shown by the visual editor; saved in the definition's rules list. */
  readonly visualRules = signal<Record<string, unknown>[]>([]);
  /** Who is signed in and what they may do. Null until the server answers. */
  readonly me = signal<Me | null>(null);
  readonly canUpload = computed(() => {
    const roles = this.me()?.roles ?? [];
    return roles.includes('ADMIN') || roles.includes('UPLOADER');
  });
  readonly canManage = computed(() => this.me()?.roles.includes('ADMIN') ?? false);
  readonly history = signal<Run[]>([]);
  readonly historyState = signal('');
  readonly historyBusy = signal(false);
  readonly historyError = signal('');
  readonly stateLabels = labels;
  readonly columnTypes = ['STRING', 'INTEGER', 'DECIMAL', 'DATE', 'BOOLEAN'];
  readonly versions = signal<SchemaVersion[]>([]);
  readonly versionsError = signal('');
  readonly versionsLoaded = signal(false);
  private versionToken = 0;
  private readonly dateFormat = new Intl.DateTimeFormat('es', {dateStyle: 'short', timeStyle: 'short'});
  readonly status = computed(() => {
    const run = this.run();
    if (run) return `${labels[run.state]} · ${run.format} · ${run.schemaName} v${run.schemaVersion}`;
    if (this.runError()) return 'No se pudo consultar la ejecución.';
    return this.runId() ? 'Consultando ejecución…' : 'Selecciona un archivo o busca una ejecución.';
  });
  readonly validRows = computed(() => {
    const run = this.run();
    return run?.totalRows == null || run.invalidRows == null ? null : run.totalRows - run.invalidRows;
  });

  constructor() {
    void this.loadMe();
    void this.loadHistory();
    void this.loadVersions();
    inject(DestroyRef).onDestroy(() => {
      ++this.lookupToken;
      ++this.historyToken;
      ++this.versionToken;
      clearTimeout(this.timer);
    });
  }

  selectFile(file: File | null | undefined) {
    this.selectedFile = file ?? null;
    this.fileName.set(file?.name ?? '');
    const extension = file?.name.split('.').pop()?.toLowerCase() ?? '';
    const detected = formatByExtension[extension];
    if (detected) this.format.set(detected);
  }

  /** Builds a draft schema from the selected file's header and first rows, for the user to review and save. */
  async schemaFromFile() {
    const file = this.selectedFile;
    if (!file) {
      this.uploadMessage.set({text: 'Selecciona primero un archivo.', error: true});
      return;
    }
    if (this.format() !== 'CSV' && this.format() !== 'JSONL') {
      this.uploadMessage.set({text: draftUnsupported(this.format()), error: true});
      return;
    }
    try {
      const limit = 256 * 1024;
      const text = await readText(file.slice(0, limit));
      const draft = this.format() === 'JSONL' ? draftFromJsonl(text) : draftFromCsv(text, file.size > limit);
      const base = file.name.replace(/\.[^.]*$/, '').replace(/[^A-Za-z0-9_-]+/g, '_').replace(/^[^A-Za-z]+/, '');
      const name = (base || 'esquema').slice(0, 64);
      const version = String(await this.nextVersion(name));
      this.visual.set(null);
      this.definition.set(JSON.stringify(draft, null, 2));
      this.schemaFormName.set(name);
      this.schemaFormVersion.set(version);
      this.schemaMessage.set({text: `Borrador creado con ${draft.columns.length} columnas. Revisa tipos y obligatoriedad y pulsa «Guardar versión».`, error: false});
      this.uploadMessage.set(emptyMessage);
      document.getElementById('esquemas')?.scrollIntoView({behavior: 'smooth'});
    } catch (error) {
      this.uploadMessage.set({text: error instanceof Error ? error.message : 'No se pudo leer el archivo.', error: true});
    }
  }

  setIgnoreExtra(checked: boolean) {
    const current = this.definitionObject();
    if (!current) {
      this.schemaMessage.set({text: 'Corrige la definición JSON antes de cambiar esta opción.', error: true});
      return;
    }
    const parsed = {...current};
    if (checked) parsed['ignoreExtraColumns'] = true;
    else delete parsed['ignoreExtraColumns'];
    const value = JSON.stringify(parsed, null, 2);
    this.definition.set(value);
    this.definitionText.set(value);
  }

  changeFormat(value: string) {
    if ((formats as string[]).includes(value)) this.format.set(value as Format);
  }

  metric(value?: number | null) {
    return value?.toLocaleString('es') ?? '—';
  }

  date(value: string) {
    return this.dateFormat.format(new Date(value));
  }

  correction(issue: Issue): string {
    const hint = issue.suggestion;
    if (!hint) return issue.code === 'REQUIRED' ? 'Completa el campo.' : '—';
    const values = hint.candidates.join(' / ');
    switch (hint.action) {
      case 'REPLACE': return 'Propuesta: ' + values;
      case 'REVIEW_UNIQUENESS': return 'Comprueba la unicidad de: ' + values;
      case 'REVIEW_DUPLICATE': return 'Revisa la primera aparición en la fila ' + hint.relatedRow + '.';
      case 'CONFIRM_DATE_FORMAT': return values ? 'Confirma el formato de origen: ' + values : 'Revisa el formato de la fecha.';
      default: return 'Revisión manual.';
    }
  }

  addRule() {
    this.visualRules.update(rules => rules.length >= 20 ? rules : [...rules, {type: 'ORDER'}]);
  }

  removeRule(index: number) {
    this.visualRules.update(rules => rules.filter((_, position) => position !== index));
  }

  /** Changing the type drops the fields of the other rule type, so a stale column never reaches the server. */
  updateRule(index: number, key: string, value: string) {
    this.visualRules.update(rules => rules.map((rule, position) => {
      if (position !== index) return rule;
      return key === 'type' ? {type: value} : {...rule, [key]: value};
    }));
  }

  partsOf(rule: Record<string, unknown>): string[] {
    const parts = rule['parts'];
    return Array.isArray(parts) ? parts.map(String) : [];
  }

  togglePart(index: number, name: string, included: boolean) {
    this.visualRules.update(rules => rules.map((rule, position) => {
      if (position !== index) return rule;
      const current = this.partsOf(rule);
      if (included === current.includes(name)) return rule;
      return {...rule, parts: included ? [...current, name] : current.filter(part => part !== name)};
    }));
  }

  columnNames(columns: Record<string, unknown>[]): string[] {
    return columns.map(column => this.field(column, 'name')).filter(name => name !== '');
  }

  numericNames(columns: Record<string, unknown>[]): string[] {
    return columns.filter(column => column['type'] === 'INTEGER' || column['type'] === 'DECIMAL')
      .map(column => this.field(column, 'name')).filter(name => name !== '');
  }

  private async loadMe() {
    try {
      this.me.set(await firstValueFrom(this.http.get<Me>('/api/me')));
    } catch {
      this.me.set(null);
    }
  }

  startVisual(value: string) {
    try {
      const parsed = JSON.parse(value);
      if (!Array.isArray(parsed?.columns) || parsed.columns.some((column: unknown) =>
        !column || typeof column !== 'object' || Array.isArray(column))) {
        throw new Error('La definición debe contener una lista de columnas.');
      }
      this.visual.set(parsed.columns);
      this.visualRules.set(Array.isArray(parsed.rules) ? parsed.rules : []);
      this.schemaMessage.set(emptyMessage);
    } catch {
      this.schemaMessage.set({text: 'Corrige la definición JSON antes de abrir el editor visual.', error: true});
    }
  }

  updateColumn(index: number, key: string, value: unknown) {
    this.visual.update(columns => columns?.map((column, position) => {
      if (position !== index) return column;
      const updated = {...column, [key]: value};
      if (key === 'type') {
        if (value !== 'STRING') delete updated['format'];
        if (value !== 'DECIMAL') delete updated['inputDecimalSeparator'];
        if (value !== 'INTEGER' && value !== 'DECIMAL') {
          delete updated['min'];
          delete updated['max'];
        }
      }
      return updated;
    }) ?? null);
  }

  addColumn() {
    this.visual.update(columns => [...(columns ?? []), {name: '', type: 'STRING'}]);
  }

  removeColumn(index: number) {
    this.visual.update(columns => columns?.filter((_, position) => position !== index) ?? null);
  }

  applyVisual() {
    const current = this.definitionObject();
    if (!current) {
      this.schemaMessage.set({text: 'Corrige la definición JSON antes de usar el editor visual.', error: true});
      return;
    }
    const rules = this.visualRules();
    const value = JSON.stringify({...current, columns: this.visual(), rules: rules.length ? rules : undefined}, null, 2);
    this.definition.set(value);
    this.definitionText.set(value);
    this.visual.set(null);
  }

  field(column: Record<string, unknown>, name: string) {
    return String(column[name] ?? '');
  }

  numericField(index: number, name: string, value: string) {
    this.updateColumn(index, name, value === '' ? null : Number(value));
  }

  canDownloadRows(expiry: string) {
    return Date.parse(expiry) > Date.now();
  }

  stageEdit(issue: Issue, value: string) {
    this.edits.update(items => [...items.filter(item => item.row !== issue.row || item.column !== issue.column),
      {row: issue.row, column: issue.column, value}]);
  }

  removeEdit(edit: Edit) {
    this.edits.update(items => items.filter(item => item !== edit));
  }

  revalidate() {
    const id = this.runId();
    const token = this.lookupToken;
    return this.perform(this.correctionBusy, this.correctionMessage, async () => {
      const result = await firstValueFrom(this.http.post<{id: string}>(
        `/api/runs/${encodeURIComponent(id)}/corrections`, {edits: this.edits()}));
      if (token === this.lookupToken) this.watch(result.id);
      return '';
    });
  }

  async loadVersions(prefix = '') {
    const token = ++this.versionToken;
    this.versionsError.set('');
    try {
      const params = new HttpParams().set('prefix', prefix);
      const versions = await firstValueFrom(this.http.get<SchemaVersion[]>('/api/schemas', {params}));
      if (token === this.versionToken) {
        this.versions.set(versions);
        this.versionsLoaded.set(true);
      }
    } catch (error) {
      if (token === this.versionToken) this.versionsError.set(this.describe(error));
    }
  }

  useVersion(value: string) {
    const entry = this.versions().find(version => version.name + ':' + version.version === value);
    if (!entry) return;
    this.uploadName.set(entry.name);
    this.uploadVersion.set(String(entry.version));
  }

  filterHistory(state: string) {
    this.historyState.set(state);
    this.history.set([]);
    void this.loadHistory();
  }

  async loadHistory() {
    const token = ++this.historyToken;
    const state = this.historyState();
    this.historyBusy.set(true);
    this.historyError.set('');
    try {
      const params = state ? new HttpParams().set('state', state) : new HttpParams();
      const result = await firstValueFrom(this.http.get<Run[]>('/api/runs', {params}));
      if (token === this.historyToken) this.history.set(result);
    } catch (error) {
      if (token === this.historyToken) this.historyError.set(this.describe(error));
    } finally {
      if (token === this.historyToken) this.historyBusy.set(false);
    }
  }

  openRun(id: string) {
    this.watch(id);
  }

  save(event: Event, name: string, version: string, value: string) {
    event.preventDefault();
    return this.perform(this.schemaBusy, this.schemaMessage, async () => {
      let body: unknown;
      try {
        body = JSON.parse(value);
      } catch {
        throw new Error('La definición debe ser JSON válido.');
      }
      await firstValueFrom(this.http.put(this.schemaPath(name, version), body));
      void this.loadVersions();
      this.schemaFormName.set(name);
      this.schemaFormVersion.set(version);
      this.uploadName.set(name);
      this.uploadVersion.set(version);
      return 'Versión disponible para validar archivos.';
    });
  }

  load(name: HTMLInputElement, version: HTMLInputElement) {
    if (!name.reportValidity() || !version.reportValidity()) return;
    return this.perform(this.schemaBusy, this.schemaMessage, async () => {
      const data = await firstValueFrom(this.http.get(this.schemaPath(name.value, version.value)));
      this.definition.set(JSON.stringify(data, null, 2));
      return 'Versión cargada.';
    });
  }

  submit(event: Event, form: HTMLFormElement) {
    event.preventDefault();
    return this.perform(this.uploadBusy, this.uploadMessage, () => this.send(new FormData(form)));
  }

  demo() {
    return this.perform(this.uploadBusy, this.uploadMessage, async () => {
      await firstValueFrom(this.http.put(this.schemaPath('customers', '1'), demoSchema));
      void this.loadVersions();
      const data = new FormData();
      data.set('schemaName', 'customers');
      data.set('schemaVersion', '1');
      data.set('format', 'CSV');
      data.set('file', new File([demoCsv], 'customers.csv', {type: 'text/csv'}));
      return this.send(data);
    });
  }

  lookup(event: Event, id: string) {
    event.preventDefault();
    this.watch(id.trim());
  }

  private async send(data: FormData) {
    const file = data.get('file');
    if (!(file instanceof File) || !file.size) throw new Error('Selecciona un archivo con contenido.');
    if (file.size > 20 * 1024 * 1024) throw new Error('El archivo supera los 20 MiB.');
    const sheet = data.get('sheet');
    if (typeof sheet !== 'string' || !sheet.trim()) data.delete('sheet');
    let id: string;
    let reused: boolean;
    try {
      const response = await firstValueFrom(this.http.post<{id: string}>('/api/runs', data, {observe: 'response'}));
      id = response.body?.id ?? '';
      reused = response.status === 200;
    } catch (error) {
      if (error instanceof HttpErrorResponse && error.status === 404) {
        throw new Error(`El esquema «${data.get('schemaName')}» v${data.get('schemaVersion')} no está registrado. `
          + 'Guárdalo con «Guardar versión» en «Esquemas versionados» o pulsa «Ejecutar ejemplo».');
      }
      throw error;
    }
    this.watch(id);
    void this.loadHistory();
    return reused
      ? 'Ese archivo ya se validó con este esquema. Se muestra el resultado anterior, sin volver a validarlo.'
      : 'Archivo aceptado. Consulta su estado en Resultados.';
  }

  private watch(id: string) {
    const token = ++this.lookupToken;
    clearTimeout(this.timer);
    this.runId.set(id);
    this.run.set(null);
    this.runError.set('');
    this.issues.set(null);
    this.issueError.set('');
    this.edits.set([]);
    this.original.set(null);
    this.correctionMessage.set(emptyMessage);
    void this.refresh(id, token);
  }

  private async refresh(id: string, token: number) {
    try {
      const run = await firstValueFrom(this.http.get<Run>(`/api/runs/${encodeURIComponent(id)}`));
      if (token !== this.lookupToken) return;
      this.run.set(run);
      if (run.parentRunId && !this.original()) void this.loadOriginal(run.parentRunId, token);
      if (run.state === 'FAILED') {
        this.runError.set(run.error ? translate(run.error) || run.error : 'La validación ha fallado.');
      }
      if (run.state === 'QUEUED' || run.state === 'RUNNING') {
        this.timer = setTimeout(() => void this.refresh(id, token), 800);
      } else {
        void this.loadHistory();
        if (run.state === 'COMPLETED') void this.loadIssues(id, token);
      }
    } catch (error) {
      if (token === this.lookupToken) this.runError.set(this.describe(error));
    }
  }

  private async loadOriginal(id: string, token: number) {
    try {
      const original = await firstValueFrom(this.http.get<Run>(`/api/runs/${encodeURIComponent(id)}`));
      if (token === this.lookupToken) this.original.set(original);
    } catch {
      // The parent link is still available if fetching comparison counts fails.
    }
  }

  private async loadIssues(id: string, token: number) {
    try {
      const issues = await firstValueFrom(this.http.get<Issue[]>(`/api/runs/${encodeURIComponent(id)}/issues`));
      if (token === this.lookupToken) this.issues.set(issues);
    } catch (error) {
      if (token === this.lookupToken) this.issueError.set(this.describe(error));
    }
  }

  /** Next free version for a schema name. Names sort so the exact name comes first, newest version first. */
  private async nextVersion(name: string): Promise<number> {
    const params = new HttpParams().set('prefix', name).set('limit', '100');
    const versions = await firstValueFrom(this.http.get<SchemaVersion[]>('/api/schemas', {params}));
    const used = versions.filter(entry => entry.name === name).map(entry => entry.version);
    return used.length ? Math.max(...used) + 1 : 1;
  }

  private schemaPath(name: string, version: string) {
    return `/api/schemas/${encodeURIComponent(name)}/versions/${encodeURIComponent(version)}`;
  }

  private async perform(busy: WritableSignal<boolean>, message: WritableSignal<Message>, work: () => Promise<string>) {
    if (busy()) return;
    busy.set(true);
    message.set(emptyMessage);
    try {
      message.set({text: await work(), error: false});
    } catch (error) {
      message.set({text: this.describe(error), error: true});
    } finally {
      busy.set(false);
    }
  }

  private describe(error: unknown): string {
    if (!(error instanceof HttpErrorResponse)) return error instanceof Error ? error.message : 'Error inesperado.';
    const fallback: Record<number, string> = {
      0: 'No se pudo conectar con DataClean.',
      400: 'Revisa los datos enviados.',
      401: 'Usuario o contraseña no válidos. Vuelve a introducirlos en el aviso del navegador.',
      403: 'Tu usuario no tiene permiso para esta operación.',
      404: 'No se encontró el esquema o la ejecución.',
      409: 'La versión ya existe con una definición diferente.',
      410: 'Las filas conservadas han caducado.',
      413: 'El archivo supera el límite de carga.',
      422: 'No se puede procesar la solicitud.',
      429: 'Demasiadas peticiones seguidas. Espera un minuto e inténtalo de nuevo.',
    };
    const detail = typeof error.error?.detail === 'string' ? error.error.detail : '';
    return (detail && translate(detail)) || fallback[error.status] || `Error HTTP ${error.status}.`;
  }
}
