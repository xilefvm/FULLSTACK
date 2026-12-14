import {provideHttpClient} from '@angular/common/http';
import {HttpTestingController, provideHttpClientTesting} from '@angular/common/http/testing';
import {TestBed} from '@angular/core/testing';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {Dashboard} from './dashboard';

describe('visual cross-column rules', () => {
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

  it('writes the visual rules into the definition, and drops them when there are none', () => {
    dashboard.definition.set(JSON.stringify({
      columns: [
        {name: 'start', type: 'DATE'}, {name: 'end', type: 'DATE'},
      ],
      rules: [{type: 'ORDER', before: 'start', after: 'end'}],
    }));
    dashboard.startVisual(dashboard.definitionText());
    expect(dashboard.visualRules()).toEqual([{type: 'ORDER', before: 'start', after: 'end'}]);

    dashboard.applyVisual();
    expect(JSON.parse(dashboard.definition()).rules).toEqual([{type: 'ORDER', before: 'start', after: 'end'}]);

    dashboard.startVisual(dashboard.definitionText());
    dashboard.removeRule(0);
    dashboard.applyVisual();
    expect(JSON.parse(dashboard.definition())).not.toHaveProperty('rules');
  });

  it('keeps only the fields of the chosen rule type', () => {
    dashboard.addRule();
    dashboard.updateRule(0, 'before', 'start');
    dashboard.updateRule(0, 'type', 'SUM');
    expect(dashboard.visualRules()[0]).toEqual({type: 'SUM'});
  });

  it('adds and removes parts for a SUM rule and never lists the total twice', () => {
    dashboard.addRule();
    dashboard.updateRule(0, 'type', 'SUM');
    dashboard.updateRule(0, 'total', 'gross');
    dashboard.togglePart(0, 'net', true);
    dashboard.togglePart(0, 'tax', true);
    dashboard.togglePart(0, 'net', true);
    expect(dashboard.partsOf(dashboard.visualRules()[0])).toEqual(['net', 'tax']);
    dashboard.togglePart(0, 'net', false);
    expect(dashboard.partsOf(dashboard.visualRules()[0])).toEqual(['tax']);
  });

  it('caps the number of rules at 20, the same limit the server enforces', () => {
    for (let i = 0; i < 25; i++) dashboard.addRule();
    expect(dashboard.visualRules()).toHaveLength(20);
  });

  it('offers only numeric columns for sums', () => {
    const columns = [
      {name: 'start', type: 'DATE'}, {name: 'net', type: 'DECIMAL'},
      {name: 'count', type: 'INTEGER'}, {name: 'label', type: 'STRING'},
    ];
    expect(dashboard.numericNames(columns)).toEqual(['net', 'count']);
    expect(dashboard.columnNames(columns)).toEqual(['start', 'net', 'count', 'label']);
  });
});

describe('roles in the panel', () => {
  it('lets a viewer read but not upload, save schemas or revalidate', async () => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    const http = TestBed.inject(HttpTestingController);
    const dashboard = TestBed.runInInjectionContext(() => new Dashboard());
    http.expectOne(request => request.url === '/api/runs').flush([]);
    http.expectOne(request => request.url === '/api/schemas').flush([]);
    http.expectOne(request => request.url === '/api/me').flush({username: 'viewer', roles: ['VIEWER']});
    await new Promise(resolve => setTimeout(resolve));
    expect(dashboard.me()?.roles).toEqual(['VIEWER']);
    expect(dashboard.canUpload()).toBe(false);
    expect(dashboard.canManage()).toBe(false);
    http.verify();
  });

  it('lets an uploader upload but not manage schemas', async () => {
    TestBed.configureTestingModule({providers: [provideHttpClient(), provideHttpClientTesting()]});
    const http = TestBed.inject(HttpTestingController);
    const dashboard = TestBed.runInInjectionContext(() => new Dashboard());
    http.expectOne(request => request.url === '/api/runs').flush([]);
    http.expectOne(request => request.url === '/api/schemas').flush([]);
    http.expectOne(request => request.url === '/api/me').flush({username: 'uploader', roles: ['UPLOADER']});
    await new Promise(resolve => setTimeout(resolve));
    expect(dashboard.me()?.roles).toEqual(['UPLOADER']);
    expect(dashboard.canUpload()).toBe(true);
    expect(dashboard.canManage()).toBe(false);
    http.verify();
  });
});
