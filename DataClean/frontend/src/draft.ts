export interface DraftColumn {
  name: string;
  type: string;
  required: boolean;
}

export function readText(blob: Blob): Promise<string> {
  return blob.arrayBuffer().then(buffer => {
    try {
      return new TextDecoder('utf-8', {fatal: true}).decode(buffer);
    } catch {
      return new TextDecoder('windows-1252').decode(buffer);
    }
  }).then(text => text.replace(/^\ufeff/, ''));
}

export function splitCsvLine(line: string, delimiter: string): string[] {
  const cells: string[] = [];
  let cell = '';
  let quoted = false;
  for (let i = 0; i < line.length; i++) {
    const char = line[i];
    if (quoted) {
      if (char === '"' && line[i + 1] === '"') { cell += '"'; i++; }
      else if (char === '"') quoted = false;
      else cell += char;
    } else if (char === '"') quoted = true;
    else if (char === delimiter) { cells.push(cell); cell = ''; }
    else cell += char;
  }
  cells.push(cell);
  return cells;
}

export function inferType(values: string[]): string {
  const filled = values.map(value => value.trim()).filter(value => value !== '');
  if (!filled.length) return 'STRING';
  const all = (pattern: RegExp) => filled.every(value => pattern.test(value));
  if (all(/^[+-]?\d+$/) && filled.every(value => value.replace(/^[+-]/, '').length < 19)) return 'INTEGER';
  if (all(/^[+-]?\d+(\.\d+)?$/)) return 'DECIMAL';
  if (all(/^\d{4}-\d{2}-\d{2}$/)) return 'DATE';
  if (all(/^(true|false)$/)) return 'BOOLEAN';
  return 'STRING';
}

export function buildDraft(names: string[], sample: (name: string) => string[], delimiter?: string) {
  const seen = new Set<string>();
  const columns: DraftColumn[] = names.map(raw => raw.trim()).map(name => {
    if (!name || name.length > 128 || /[\u0000-\u001f\u007f-\u009f]/.test(name)) {
      throw new Error(`La cabecera tiene una columna vacía o con un nombre no válido («${name}»).`);
    }
    if (seen.has(name)) throw new Error(`La columna «${name}» está repetida en la cabecera.`);
    seen.add(name);
    const values = sample(name);
    return {name, type: inferType(values), required: values.length > 0 && values.every(value => value.trim() !== '')};
  });
  if (!columns.length || columns.length > 100) throw new Error('El archivo debe tener entre 1 y 100 columnas.');
  return delimiter ? {delimiter, columns} : {columns};
}

export function draftFromCsv(text: string, truncated: boolean) {
  const lines = text.split(/\r?\n/).filter(line => line.trim() !== '').slice(0, 201);
  if (!lines.length) throw new Error('El archivo está vacío.');
  const delimiter = [',', ';', '\t', '|'].map(candidate =>({candidate, cells: splitCsvLine(lines[0], candidate).length}))
    .sort((a, b) => b.cells - a.cells)[0].candidate;
  const header = splitCsvLine(lines[0], delimiter);
  // Lines are split naively here: quoted values with line breaks only affect the type guess, not validation.
  const rows = lines.slice(1, truncated ? -1 : undefined).map(line => splitCsvLine(line, delimiter)).filter(row => row.length === header.length && row.some(cell => cell.trim() !== ''));
  return buildDraft(header, name => rows.map(row => row[header.findIndex(cell => cell.trim() === name)] ?? ''), delimiter);
}

export function draftFromJsonl(text: string) {
  const lines = text.split(/\r?\n/).filter(line => line.trim() !== '').slice(0, 200);
  const records: Record<string, unknown>[] = [];
  for (const line of lines) {
    try {
      const value = JSON.parse(line);
      if (value && typeof value === 'object' && !Array.isArray(value)) records.push(value);
    } catch {
      break; // the last line may be cut by the sample size
    }
  }
  if (!records.length) throw new Error('No se encontró ningún objeto JSON en el archivo.');
  const names = [...new Set(records.flatMap(record => Object.keys(record)))];
  return buildDraft(names, name => records.map(record => {
    const value = record[name];
    return value === null || value === undefined ? '' : typeof value === 'object' ? 'x' : String(value);
  }));
}


/** Parses a JSON object; returns null for invalid JSON, arrays and non-object values. */
export function parseObject(text: string): Record<string, unknown> | null {
  try {
    const value: unknown = JSON.parse(text);
    return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : null;
  } catch {
    return null;
  }
}

