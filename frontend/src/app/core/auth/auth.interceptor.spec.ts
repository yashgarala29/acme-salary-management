import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../config/api.config';
import { authInterceptor } from './auth.interceptor';
import { AuthStore } from './auth.store';

describe('authInterceptor security boundaries', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let authStore: AuthStore;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', children: [] },
          { path: 'access-denied', children: [] },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    });

    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    authStore = TestBed.inject(AuthStore);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function authenticate(): void {
    authStore.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'jwt-secret-token', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });
  }

  it('attaches bearer token only to same-origin /api/v1 endpoints excluding /auth/login', () => {
    authenticate();

    http.get('/api/v1/catalogs').subscribe();
    const catalogReq = httpMock.expectOne('/api/v1/catalogs');
    expect(catalogReq.request.headers.get('Authorization')).toBe('Bearer jwt-secret-token');
    catalogReq.flush({ countries: [], currencies: [], departments: [] });

    http.post('/api/v1/auth/login', { username: 'a', password: 'b' }).subscribe();
    const loginReq = httpMock.expectOne('/api/v1/auth/login');
    expect(loginReq.request.headers.has('Authorization')).toBe(false);
    loginReq.flush({});

    http.get('https://evil.example/api/v1/catalogs').subscribe();
    const externalReq = httpMock.expectOne('https://evil.example/api/v1/catalogs');
    expect(externalReq.request.headers.has('Authorization')).toBe(false);
    externalReq.flush({});

    http.get('//evil.example/api/v1/employees').subscribe();
    const protoRelReq = httpMock.expectOne('//evil.example/api/v1/employees');
    expect(protoRelReq.request.headers.has('Authorization')).toBe(false);
    protoRelReq.flush({});
  });

  it('triggers a single re-authentication flow across concurrent 401 responses', () => {
    authenticate();
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    http.get('/api/v1/employees').subscribe({ error: () => void 0 });
    http.get('/api/v1/catalogs').subscribe({ error: () => void 0 });

    const req1 = httpMock.expectOne('/api/v1/employees');
    const req2 = httpMock.expectOne('/api/v1/catalogs');
    req1.flush({}, { status: 401, statusText: 'Unauthorized' });
    req2.flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(navSpy).toHaveBeenCalledTimes(1);
    expect(authStore.isAuthenticated()).toBe(false);
  });

  it('navigates to /access-denied on 403 Forbidden for protected API calls', () => {
    authenticate();
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    http.get('/api/v1/reports/pay-summary').subscribe({ error: () => void 0 });
    httpMock
      .expectOne('/api/v1/reports/pay-summary')
      .flush(
        { code: 'FORBIDDEN', message: 'Missing scope' },
        { status: 403, statusText: 'Forbidden' },
      );

    expect(navSpy).toHaveBeenCalledWith('/access-denied');
  });
});
