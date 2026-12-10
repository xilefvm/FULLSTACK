import { describe, expect, it } from 'vitest';
import { buildDraft, draftFromCsv, draftFromJsonl, inferType, parseObject, readText, splitCsvLine } from './draft';

describe('splitCsvLine', () => {
  it('splits on the delimiter and keeps quoted delimiters and escaped quotes', () => {
    expect(splitCsvLine('1,"Pérez, Luis","say ""hi"""', ',')).toEqual(['1', 'Pérez, Luis', 'say "hi"']);
  });

  it('keeps empty trailing cells', () => {
    expect(splitCsvLine('a,,', ',')).toEqual(['a', '', '']);
  });
});

describe('inferType', () => {
  it.each([
    [['1', '-20', '+3'], 'INTEGER'],
    [['1.5', '2'], 'DECIMAL'],
    [['2026-10-01'], 'DATE'],
    [['true', 'false'], 'BOOLEAN'],
    [['Ana', '1'], 'STRING'],
  ])('infers the type of %j as %s', (values, type) => {
    expect(inferType(values)).toBe(type);
  });

  it('falls back to STRING when every value is empty', () => {
    expect(inferType(['', '  '])).toBe('STRING');
  });

  it('does not treat very long integers as INTEGER', () => {
    expect(inferType(['12345678901234567890'])).toBe('DECIMAL');
  });
});

describe('buildDraft', () => {
  it('marks a column as required only when every sampled value is filled', () => {
    const draft = buildDraft(['id', 'note'], name => (name === 'id' ? ['1', '2'] : ['x', '']));
    expect(draft.columns).toEqual([
      {name: 'id', type: 'INTEGER', required: true},
      {name: 'note', type: 'STRING', required: false},
    ]);
  });

  it('rejects duplicated, empty and control-character column names', () => {
    expect(() => buildDraft(['a', 'a'], () => [])).toThrow('repetida');
    expect(() => buildDraft(['a', ' '], () => [])).toThrow('vacía');
    expect(() => buildDraft(['a\u0007'], () => [])).toThrow('no válido');
  });

  it('rejects more than 100 columns', () => {
    const names = Array.from({length: 101}, (_, index) => `c${index}`);
    expect(() => buildDraft(names, () => [])).toThrow('entre 1 y 100');
  });
});

describe('draftFromCsv', () => {
  it('detects semicolon and tab delimiters from the header', () => {
    expect(draftFromCsv('id;name\n1;Ana\n', false).delimiter).toBe(';');
    expect(draftFromCsv('id\tname\n1\tAna\n', false).delimiter).toBe('\t');
  });

  it('infers types and required flags from the sampled rows', () => {
    const draft = draftFromCsv('id,email\n1,a@b.es\n2,c@d.es\n', false);
    expect(draft.columns).toEqual([
      {name: 'id', type: 'INTEGER', required: true},
      {name: 'email', type: 'STRING', required: true},
    ]);
  });

  it('ignores rows with a different number of cells', () => {
    const draft = draftFromCsv('id,age\n1,20\n2\n3,\n', false);
    expect(draft.columns.find(column => column.name === 'age')).toEqual({name: 'age', type: 'INTEGER', required: false});
  });

  it('drops the last line when the sample is truncated, since it may be cut', () => {
    const draft = draftFromCsv('id\n1\n2\n3\n4', true);
    expect(draft.columns).toEqual([{name: 'id', type: 'INTEGER', required: true}]);
  });

  it('fails on an empty file', () => {
    expect(() => draftFromCsv('  \n\n', false)).toThrow('vacío');
  });
});

describe('draftFromJsonl', () => {
  it('uses the union of keys and skips values that are not objects', () => {
    const draft = draftFromJsonl('{"id":1,"a":"x"}\n[1,2]\n{"id":2,"b":true}\n');
    expect(draft.columns.map(column => column.name)).toEqual(['id', 'a', 'b']);
    expect(draft.columns.find(column => column.name === 'b')?.type).toBe('BOOLEAN');
  });

  it('stops at a cut line instead of failing the whole sample', () => {
    const draft = draftFromJsonl('{"id":1}\n{"id":2}\n{"id":');
    expect(draft.columns).toEqual([{name: 'id', type: 'INTEGER', required: true}]);
  });

  it('fails when no object is found', () => {
    expect(() => draftFromJsonl('[1]\n"text"\n')).toThrow('No se encontró');
  });
});

describe('parseObject', () => {
  it('returns objects only', () => {
    expect(parseObject('{"columns":[]}')).toEqual({columns: []});
    expect(parseObject('[1]')).toBeNull();
    expect(parseObject('null')).toBeNull();
    expect(parseObject('{"broken"')).toBeNull();
  });
});

describe('readText', () => {
  it('decodes UTF-8 and removes the byte order mark', async () => {
    const bytes = new Uint8Array([0xef, 0xbb, 0xbf, ...new TextEncoder().encode('id,nombre\n1,María\n')]);
    expect(await readText(new Blob([bytes]))).toBe('id,nombre\n1,María\n');
  });

  it('falls back to Windows-1252 when the bytes are not valid UTF-8', async () => {
    // "María" saved by Excel on Windows: the í is the single byte 0xED.
    const bytes = new Uint8Array([0x4d, 0x61, 0x72, 0xed, 0x61]);
    expect(await readText(new Blob([bytes]))).toBe('María');
  });
});
