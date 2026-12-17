import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../config/api.config';
import { AuthStore, sanitizeReturnUrl } from './auth.store';

describe('AuthStore and returnUrl sanitization', () => {
  let store: AuthStore;
  let httpMock: HttpTestingController;
  let router: Router;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', children: [] },
          { path: 'employees', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    });
    store = TestBed.inject(AuthStore);
    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
  });

  it('sanitizes returnUrl against external and protocol-relative targets', () => {
    expect(sanitizeReturnUrl('/reports?country=IN')).toBe('/reports?country=IN');
    expect(sanitizeReturnUrl('https://evil.example/steal')).toBe('/employees');
    expect(sanitizeReturnUrl('//evil.example/steal')).toBe('/employees');
    expect(sanitizeReturnUrl('/login?next=/employees')).toBe('/employees');
    expect(sanitizeReturnUrl('/')).toBe('/employees');
    expect(sanitizeReturnUrl(null)).toBe('/employees');
  });

  it('fetches GET /session after POST /auth/login before marking session authenticated', () => {
    let resolvedActor: string | undefined;
    store.login({ username: 'reviewer', password: '  pass with spaces  ' }).subscribe((s) => {
      resolvedActor = s.actor;
    });

    const loginReq = httpMock.expectOne('/api/v1/auth/login');
    expect(loginReq.request.body).toEqual({
      username: 'reviewer',
      password: '  pass with spaces  ',
    });
    expect(store.isAuthenticated()).toBe(false);
    loginReq.flush({ accessToken: 'tok-123', tokenType: 'Bearer', expiresIn: 900 });

    const sessionReq = httpMock.expectOne('/api/v1/session');
    expect(sessionReq.request.headers.get('Authorization')).toBe('Bearer tok-123');
    sessionReq.flush({ actor: 'reviewer' });

    expect(resolvedActor).toBe('reviewer');
    expect(store.isAuthenticated()).toBe(true);
    expect(store.actor()).toBe('reviewer');
    expect(store.accessToken()).toBe('tok-123');
  });

  it('ignores late /session response from an older session epoch after logout', () => {
    let errored = false;
    store.login({ username: 'reviewer', password: 'secret' }).subscribe({
      error: () => {
        errored = true;
      },
    });

    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'old-tok', tokenType: 'Bearer', expiresIn: 900 });
    const sessionReq = httpMock.expectOne('/api/v1/session');

    store.logout();
    sessionReq.flush({ actor: 'reviewer' });

    expect(errored).toBe(true);
    expect(store.isAuthenticated()).toBe(false);
    expect(store.actor()).toBeNull();
  });

  it('clears local session and informs user when server logout revocation fails', () => {
    const navigateSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    store.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok-abc', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });

    store.logout();
    expect(store.isAuthenticated()).toBe(false);
    expect(store.accessToken()).toBeNull();

    const logoutReq = httpMock.expectOne('/api/v1/auth/logout');
    expect(logoutReq.request.headers.get('Authorization')).toBe('Bearer tok-abc');
    logoutReq.flush({ message: 'down' }, { status: 503, statusText: 'Service Unavailable' });

    expect(store.notice()).toContain('server token revocation could not be confirmed');
    expect(navigateSpy).toHaveBeenCalledWith('/login');
  });

  it('expires in-memory session automatically when JWT lifetime elapses', () => {
    const navigateSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    store.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok-exp', tokenType: 'Bearer', expiresIn: 10 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });

    expect(store.isAuthenticated()).toBe(true);
    vi.advanceTimersByTime(10_000);

    expect(store.isAuthenticated()).toBe(false);
    expect(store.notice()).toContain('expired');
    expect(navigateSpy).toHaveBeenCalled();
  });
});
