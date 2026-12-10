import { describe, expect, it } from 'vitest';
import { translate } from './messages';

describe('translate', () => {
  it('translates known server messages', () => {
    expect(translate('Schema version not found')).toContain('no está registrada');
  });

  it('translates messages that carry column names', () => {
    expect(translate('Header does not match the schema. Missing columns: id, name. Unexpected columns: x.'))
      .toBe('La cabecera del archivo no coincide con el esquema. Faltan las columnas: id, name. Sobran o no se reconocen: x.');
  });

  it('translates messages with line numbers', () => {
    expect(translate('Malformed JSON on line 7')).toBe('JSON mal formado en la línea 7.');
  });

  it('returns an empty string for unknown messages', () => {
    expect(translate('Something new')).toBe('');
  });
});
