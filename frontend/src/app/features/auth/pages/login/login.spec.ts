import { HttpHeaders, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { LoginPage } from './login';

describe('LoginPage authentication, validation, and 429 countdown', () => {
  let fixture: ComponentFixture<LoginPage>;
  let component: LoginPage;
  let httpMock: HttpTestingController;
  let router: Router;

  beforeEach(async () => {
    vi.useFakeTimers();
    await TestBed.configureTestingModule({
      imports: [LoginPage],
      providers: [
        provideRouter([{ path: 'employees', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(LoginPage);
    component = fixture.componentInstance;
    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
  });

  it('validates 72 UTF-8 byte password limit cleanly without truncating multibyte characters', () => {
    component.form.controls.username.setValue('hr.reviewer');
    // 19 4-byte emoji characters = 76 UTF-8 bytes (> 72 limit) even though string.length === 38
    component.form.controls.password.setValue('🚀'.repeat(19));
    expect(component.form.controls.password.valid).toBe(false);

    // 18 4-byte emoji characters = 72 UTF-8 bytes
    component.form.controls.password.setValue('🚀'.repeat(18));
    expect(component.form.controls.password.valid).toBe(true);
  });

  it('preserves password whitespace and distinguishes 401 vs 503 vs 429 Retry-After countdown', () => {
    const host = fixture.nativeElement as HTMLElement;
    const toggleBtn = host.querySelector<HTMLButtonElement>('button[aria-label="Show password"]')!;
    expect(toggleBtn.getAttribute('aria-pressed')).toBe('false');
    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-pressed')).toBe('true');

    component.form.setValue({ username: 'reviewer', password: '  exact spaces  ' });
    component.submit();

    const login401 = httpMock.expectOne('/api/v1/auth/login');
    expect(login401.request.body).toEqual({ username: 'reviewer', password: '  exact spaces  ' });
    login401.flush(
      { code: 'UNAUTHENTICATED', message: 'Invalid username or password.' },
      { status: 401, statusText: 'Unauthorized' },
    );
    fixture.detectChanges();
    expect(component.formError()).toContain('Invalid username or password');

    component.submit();
    httpMock.expectOne('/api/v1/auth/login').flush(
      {
        code: 'VALIDATION',
        message: 'Check your credentials format.',
        fieldErrors: { username: 'Username format is invalid' },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();
    expect(component.fieldError('username')).toBe('Username format is invalid');
    component.form.controls.username.setValue('reviewer');

    component.submit();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({}, { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();
    expect(component.formError()).toContain('temporarily unavailable');

    component.submit();
    httpMock.expectOne('/api/v1/auth/login').flush(
      { code: 'TOO_MANY_REQUESTS', message: 'Too many attempts' },
      {
        status: 429,
        statusText: 'Too Many Requests',
        headers: new HttpHeaders({ 'Retry-After': '3' }),
      },
    );
    fixture.detectChanges();

    expect(component.throttleRemainingSeconds()).toBe(3);
    expect(component.submitDisabled()).toBe(true);
    vi.advanceTimersByTime(3000);
    expect(component.throttleRemainingSeconds()).toBe(0);
    expect(component.submitDisabled()).toBe(false);

    // Navigate on valid login + /session
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    component.submit();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });
    expect(navSpy).toHaveBeenCalledWith('/employees');
  });

  it('handles HTTP 500 server failures and missing Retry-After headers safely with 60s default cooldown', () => {
    component.form.setValue({ username: 'reviewer', password: 'valid-password' });

    component.submit();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ code: 'INTERNAL_ERROR' }, { status: 500, statusText: 'Internal Server Error' });
    fixture.detectChanges();
    expect(component.formError()).toBeTruthy();
    expect(component.throttleRemainingSeconds()).toBe(0);

    component.submit();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush(
        { code: 'TOO_MANY_REQUESTS', message: 'Throttled' },
        { status: 429, statusText: 'Too Many Requests' },
      );
    fixture.detectChanges();

    expect(component.throttleRemainingSeconds()).toBe(60);
    expect(component.submitDisabled()).toBe(true);
    vi.advanceTimersByTime(60_000);
    expect(component.throttleRemainingSeconds()).toBe(0);
    expect(component.submitDisabled()).toBe(false);
  });
});
