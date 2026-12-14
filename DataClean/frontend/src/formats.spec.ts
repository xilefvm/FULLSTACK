import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { draftFromCsv } from './draft';
import { translate } from './messages';
import { Dashboard } from './dashboard';

describe('input formats', () => {
  it('detects the pipe delimiter when drafting from a CSV file', () => {
    expect(draftFromCsv('id|name\n1|Ana\n', false).delimiter).toBe('|');
  });

  it('translates the new server messages for the new formats', () => {
    expect(translate('Fixed-width columns overlap: dni and nombre'))
      .toBe('Las columnas de ancho fijo «dni» y «nombre» se solapan.');
    expect(translate('XML files need column names that are valid XML element names')).toContain('XML');
    expect(translate('Expected a JSON object at array position 4')).toBe('Se esperaba un objeto JSON en la posición 4 del array.');
    expect(translate('Delimiter must be comma, semicolon, tab or pipe')).toContain('barra vertical');
  });
});

describe('Dashboard format selection', () => {
  let http: HttpTestingController;
  let dashboard: Dashboard;

  beforeEach(() => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    http = TestBed.inject(HttpTestingController);
    dashboard = TestBed.runInInjectionContext(() => new Dashboard());
    http.expectOne(request => request.url === '/api/runs').flush([]);
    http.expectOne(request => request.url === '/api/schemas').flush([]);
    http.expectOne(request => request.url === '/api/me').flush({username: 'admin', roles: ['ADMIN']});
  });

  afterEach(() => http.verify());

  it('selects the format from the extension, including .dat as fixed width', () => {
    dashboard.selectFile(new File(['x'], 'saldos.dat'));
    expect(dashboard.format()).toBe('FIXED_WIDTH');

    dashboard.selectFile(new File(['<rows/>'], 'clientes.XML'));
    expect(dashboard.format()).toBe('XML');

    dashboard.selectFile(new File(['[]'], 'clientes.json'));
    expect(dashboard.format()).toBe('JSON');

    dashboard.selectFile(new File(['x'], 'hoja.xls'));
    expect(dashboard.format()).toBe('XLS');
  });

  it('keeps the current format for an ambiguous .txt file', () => {
    dashboard.changeFormat('JSONL');
    dashboard.selectFile(new File(['id\n1\n'], 'datos.txt'));
    expect(dashboard.format()).toBe('JSONL');
  });

  it('ignores unknown formats', () => {
    dashboard.changeFormat('PDF');
    expect(dashboard.format()).toBe('CSV');
  });

  it('explains that fixed-width and XML columns are defined by hand', async () => {
    dashboard.selectFile(new File(['x'], 'saldos.dat'));
    await dashboard.schemaFromFile();
    expect(dashboard.uploadMessage().text).toContain('ancho fijo');

    dashboard.selectFile(new File(['<rows/>'], 'clientes.xml'));
    await dashboard.schemaFromFile();
    expect(dashboard.uploadMessage().text).toContain('Para este formato');
  });
});
