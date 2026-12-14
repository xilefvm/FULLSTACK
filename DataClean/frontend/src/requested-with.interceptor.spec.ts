import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { requestedWithInterceptor } from './requested-with.interceptor';

describe('requestedWithInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([requestedWithInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('adds the header the API requires to every request', () => {
    http.put('/api/schemas/x/versions/1', {}).subscribe();
    const request = backend.expectOne('/api/schemas/x/versions/1');
    expect(request.request.headers.get('X-Requested-With')).toBe('DataClean');
    request.flush({});
  });
});
