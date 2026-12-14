import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Dashboard } from './dashboard';

describe('Dashboard', () => {
  let http: HttpTestingController;
  let dashboard: Dashboard;

  beforeEach(() => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    http = TestBed.inject(HttpTestingController);
    dashboard = TestBed.runInInjectionContext(() => new Dashboard());
    // The constructor loads the history and the schema versions.
    http.expectOne(request => request.url === '/api/runs').flush([]);
    http.expectOne(request => request.url === '/api/schemas').flush([]);
    http.expectOne(request => request.url === '/api/me').flush({username: 'admin', roles: ['ADMIN']});
  });

  afterEach(() => http.verify());

  describe('ignoreExtraColumns checkbox', () => {
    it('adds and removes ignoreExtraColumns in the definition', () => {
      dashboard.definition.set(JSON.stringify({columns: [{name: 'id', type: 'INTEGER'}]}));

      dashboard.setIgnoreExtra(true);
      expect(dashboard.ignoreExtra()).toBe(true);
      expect(JSON.parse(dashboard.definition()).ignoreExtraColumns).toBe(true);

      dashboard.setIgnoreExtra(false);
      expect(dashboard.ignoreExtra()).toBe(false);
      expect(JSON.parse(dashboard.definition())).not.toHaveProperty('ignoreExtraColumns');
    });

    it('leaves an invalid definition untouched and reports it', () => {
      dashboard.definition.set('{"columns":');

      dashboard.setIgnoreExtra(true);

      expect(dashboard.definitionValid()).toBe(false);
      expect(dashboard.definition()).toBe('{"columns":');
      expect(dashboard.schemaMessage()).toEqual({text: 'Corrige la definición JSON antes de cambiar esta opción.', error: true});
    });
  });

  describe('visual column editor', () => {
    it('writes the edited columns into the definition and keeps the other keys', () => {
      dashboard.definition.set(JSON.stringify({delimiter: ';', columns: []}));
      dashboard.startVisual(dashboard.definitionText());

      dashboard.addColumn();
      dashboard.updateColumn(0, 'name', 'id');
      dashboard.updateColumn(0, 'type', 'INTEGER');
      dashboard.applyVisual();

      expect(JSON.parse(dashboard.definition())).toEqual({delimiter: ';', columns: [{name: 'id', type: 'INTEGER'}]});
      expect(dashboard.visual()).toBeNull();
    });

    it('refuses to apply the columns over an invalid definition', () => {
      dashboard.definition.set('{');
      dashboard.visual.set([{name: 'id', type: 'STRING'}]);

      dashboard.applyVisual();

      expect(dashboard.visual()).not.toBeNull();
      expect(dashboard.definition()).toBe('{');
      expect(dashboard.schemaMessage().error).toBe(true);
    });

    it('reports a definition without a column list when opening the editor', () => {
      dashboard.definition.set('{"columns":"id"}');
      dashboard.startVisual(dashboard.definitionText());
      expect(dashboard.visual()).toBeNull();
      expect(dashboard.schemaMessage().error).toBe(true);
    });
  });

  describe('schema draft from a file', () => {
    it('proposes the next free version of the schema name, asking the server for its versions', async () => {
      dashboard.selectFile(new File(['id,name\n1,Ana\n'], 'customers.csv', {type: 'text/csv'}));

      const draft = dashboard.schemaFromFile();
      const versions = await vi.waitFor(() => http.expectOne(request => request.url === '/api/schemas'));
      expect(versions.request.params.get('prefix')).toBe('customers');
      expect(versions.request.params.get('limit')).toBe('100');
      versions.flush([{name: 'customers', version: 1}, {name: 'customers', version: 4}, {name: 'other', version: 9}]);
      await draft;

      expect(dashboard.schemaFormName()).toBe('customers');
      expect(dashboard.schemaFormVersion()).toBe('5');
      expect(JSON.parse(dashboard.definition()).columns.map((column: {name: string}) => column.name))
        .toEqual(['id', 'name']);
    });

    it('starts at version 1 when the server has no version of that name', async () => {
      dashboard.selectFile(new File(['id\n1\n'], 'ventas.csv', {type: 'text/csv'}));

      const draft = dashboard.schemaFromFile();
      (await vi.waitFor(() => http.expectOne(request => request.url === '/api/schemas'))).flush([{name: 'other', version: 3}]);
      await draft;

      expect(dashboard.schemaFormName()).toBe('ventas');
      expect(dashboard.schemaFormVersion()).toBe('1');
    });

    it('asks for a file first', async () => {
      await dashboard.schemaFromFile();
      expect(dashboard.uploadMessage()).toEqual({text: 'Selecciona primero un archivo.', error: true});
    });
  });

  describe('saving a version', () => {
    it('sends the definition, shows success and reloads the version list', async () => {
      const definition = JSON.stringify({columns: [{name: 'id', type: 'INTEGER'}]});

      const saving = dashboard.save(new Event('submit', {cancelable: true}), 'customers', '2', definition);
      const put = http.expectOne('/api/schemas/customers/versions/2');
      expect(put.request.method).toBe('PUT');
      expect(put.request.body).toEqual({columns: [{name: 'id', type: 'INTEGER'}]});
      put.flush({}, {status: 201, statusText: 'Created'});
      await saving;
      http.expectOne(request => request.url === '/api/schemas').flush([]);

      expect(dashboard.schemaMessage()).toEqual({text: 'Versión disponible para validar archivos.', error: false});
    });

    it('translates the server conflict for an immutable version', async () => {
      const saving = dashboard.save(new Event('submit', {cancelable: true}), 'customers', '1', '{"columns":[]}');
      http.expectOne('/api/schemas/customers/versions/1').flush(
        {detail: 'This schema version is immutable'}, {status: 409, statusText: 'Conflict'});
      await saving;

      expect(dashboard.schemaMessage().error).toBe(true);
      expect(dashboard.schemaMessage().text).toContain('Usa un número de versión nuevo');
    });

    it('rejects a definition that is not JSON without calling the server', async () => {
      await dashboard.save(new Event('submit', {cancelable: true}), 'customers', '1', '{');

      expect(dashboard.schemaMessage()).toEqual({text: 'La definición debe ser JSON válido.', error: true});
    });
  });

  describe('correction hints', () => {
    it('describes each suggestion action in Spanish', () => {
      type Issue = Parameters<Dashboard['correction']>[0];
      const issue = (suggestion: Issue['suggestion'], code = 'TYPE'): Issue => ({row: 2, index: 0, column: 'price', code, suggestion});

      expect(dashboard.correction(issue({action: 'REPLACE', candidates: ['10.5'], relatedRow: null})))
        .toBe('Propuesta: 10.5');
      expect(dashboard.correction(issue({action: 'REVIEW_DUPLICATE', candidates: [], relatedRow: 3})))
        .toBe('Revisa la primera aparición en la fila 3.');
      expect(dashboard.correction(issue({action: 'CONFIRM_DATE_FORMAT', candidates: ['2026-02-03'], relatedRow: null})))
        .toBe('Confirma el formato de origen: 2026-02-03');
      expect(dashboard.correction(issue(null, 'REQUIRED'))).toBe('Completa el campo.');
      expect(dashboard.correction(issue(null))).toBe('—');
    });
  });
});
