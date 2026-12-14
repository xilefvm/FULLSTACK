import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {TestBed} from '@angular/core/testing';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {Dashboard} from './dashboard';

describe('reused uploads', () => {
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

  it('says so when the server returns the existing run instead of accepting a new one', async () => {
    // The follow-up requests are not the subject of this test.
    vi.spyOn(dashboard as unknown as {watch: (id: string) => void}, 'watch').mockImplementation(() => {});
    vi.spyOn(dashboard, 'loadHistory').mockResolvedValue();

    const data = new FormData();
    data.set('schemaName', 'customers');
    data.set('schemaVersion', '1');
    data.set('format', 'CSV');
    data.set('file', new File(['id\n1\n'], 'customers.csv', {type: 'text/csv'}));

    const pending = (dashboard as unknown as {send: (form: FormData) => Promise<string>}).send(data);
    http.expectOne(request => request.url === '/api/runs' && request.method === 'POST')
      .flush({id: 'existing-run'}, {status: 200, statusText: 'OK'});

    expect(await pending).toContain('ya se validó');
  });

  it('reports a new run as accepted', async () => {
    vi.spyOn(dashboard as unknown as {watch: (id: string) => void}, 'watch').mockImplementation(() => {});
    vi.spyOn(dashboard, 'loadHistory').mockResolvedValue();

    const data = new FormData();
    data.set('schemaName', 'customers');
    data.set('schemaVersion', '1');
    data.set('format', 'CSV');
    data.set('file', new File(['id\n2\n'], 'customers.csv', {type: 'text/csv'}));

    const pending = (dashboard as unknown as {send: (form: FormData) => Promise<string>}).send(data);
    http.expectOne(request => request.url === '/api/runs' && request.method === 'POST')
      .flush({id: 'new-run'}, {status: 202, statusText: 'Accepted'});

    expect(await pending).toBe('Archivo aceptado. Consulta su estado en Resultados.');
  });
});
