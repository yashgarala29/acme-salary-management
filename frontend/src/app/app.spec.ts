import { Location } from '@angular/common';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { Title } from '@angular/platform-browser';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { of } from 'rxjs';

import { App } from './app';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { AuthStore } from './core/auth/auth.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from './core/config/api.config';
import { EmployeeDetailPage } from './features/employees/pages/employee-detail/employee-detail';
import { EmployeeRegisterPage } from './features/employees/pages/employee-register/employee-register';

describe('App foundation, guards, and routing', () => {
  let httpMock: HttpTestingController;
  let router: Router;
  let location: Location;
  let title: Title;
  let authStore: AuthStore;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    location = TestBed.inject(Location);
    title = TestBed.inject(Title);
    authStore = TestBed.inject(AuthStore);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function signInInMemory(actor = 'hr.reviewer'): void {
    const sub = authStore.login({ username: actor, password: 'secret-password' }).subscribe();
    httpMock.expectOne('/api/v1/auth/login').flush({
      accessToken: 'jwt-token',
      tokenType: 'Bearer',
      expiresIn: 900,
    });
    httpMock.expectOne('/api/v1/session').flush({ actor });
    sub.unsubscribe();
  }

  function flushShellCatalogs(): void {
    const req = httpMock.match('/api/v1/catalogs');
    for (const r of req) {
      r.flush({
        countries: [{ code: 'IN', label: 'India' }],
        currencies: [{ code: 'INR', label: 'Indian Rupee' }],
        departments: [{ code: 'ENG', label: 'Engineering' }],
      });
    }
  }

  it('redirects unauthenticated root navigation to /login without AppShell', async () => {
    const fixture = TestBed.createComponent(App);
    expect(TestBed.inject(HttpClient)).toBeTruthy();
    expect(TestBed.inject(API_BASE_URL)).toBe('/api/v1');

    await router.navigateByUrl('/');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(location.path()).toBe('/login');
    expect(title.getTitle()).toBe('Sign in | ACME Pay');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('header.shell-header')).toBeNull();
    expect(host.querySelector('h1')?.textContent?.trim()).toBe('Sign in');
  });

  it('guards protected routes and preserves sanitized returnUrl for unauthenticated users', async () => {
    const fixture = TestBed.createComponent(App);
    await router.navigateByUrl('/reports');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(location.path()).toBe('/login?returnUrl=%2Freports');
  });

  it('redirects authenticated root and guest /login visits to /employees with accessible shell', async () => {
    signInInMemory();
    const fixture = TestBed.createComponent(App);

    await router.navigateByUrl('/login');
    await fixture.whenStable();
    flushShellCatalogs();
    for (const req of httpMock.match((r) => r.url === '/api/v1/employees')) {
      req.flush({
        items: [],
        page: 0,
        size: 25,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });
    }
    fixture.detectChanges();

    expect(location.path()).toBe('/employees');
    expect(title.getTitle()).toBe('Employees | ACME Pay');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('a.acme-skip-link')?.getAttribute('href')).toBe('#main-content');
    expect(host.querySelector('header .shell-brand')?.textContent?.trim()).toBe('ACME Pay');
    expect(host.querySelector('main#main-content')).toBeTruthy();
  });

  it('matches /employees/new before /employees/:id when authenticated', async () => {
    signInInMemory();
    const fixture = TestBed.createComponent(App);

    await router.navigateByUrl('/employees/new');
    await fixture.whenStable();
    flushShellCatalogs();
    fixture.detectChanges();

    expect(location.path()).toBe('/employees/new');
    expect(title.getTitle()).toBe('Register employee | ACME Pay');
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent?.trim()).toBe(
      'Register employee',
    );
    expect(router.routerState.root.firstChild?.firstChild?.component).toBe(EmployeeRegisterPage);
  });

  it('routes /employees/:id to EmployeeDetailPage and handles unknown routes', async () => {
    signInInMemory();
    const fixture = TestBed.createComponent(App);
    const id = 'f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e';

    await router.navigateByUrl(`/employees/${id}`);
    await fixture.whenStable();
    flushShellCatalogs();
    httpMock.expectOne(`/api/v1/employees/${id}`).flush({
      id,
      employeeCode: 'ENG-001',
      displayName: 'Aarav Patel',
      country: 'IN',
      department: 'ENG',
      currency: 'INR',
      annualAmount: '600000.00',
      version: 1,
      createdAt: '2026-01-10T09:00:00Z',
      updatedAt: '2026-01-10T09:00:00Z',
    });
    fixture.detectChanges();
    httpMock.expectOne(`/api/v1/employees/${id}/salary-history?page=0&size=25`).flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    expect(title.getTitle()).toBe('Employee details | ACME Pay');
    expect(router.routerState.root.firstChild?.firstChild?.component).toBe(EmployeeDetailPage);

    await router.navigateByUrl('/does-not-exist');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(title.getTitle()).toBe('Page not found | ACME Pay');
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent?.trim()).toBe(
      'Page not found',
    );
  });

  it('prompts on unsaved changes before leaving registration and supports /access-denied', async () => {
    signInInMemory();
    const fixture = TestBed.createComponent(App);
    const dialog = TestBed.inject(MatDialog);
    const openSpy = vi
      .spyOn(dialog, 'open')
      .mockReturnValue({ afterClosed: () => of(false) } as MatDialogRef<unknown, boolean>);

    await router.navigateByUrl('/employees/new');
    await fixture.whenStable();
    flushShellCatalogs();
    fixture.detectChanges();

    const codeInput = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[formControlName="employeeCode"]',
    )!;
    codeInput.value = 'EMP-DIRTY';
    codeInput.dispatchEvent(new Event('input'));

    await router.navigateByUrl('/access-denied');
    expect(openSpy).toHaveBeenCalledTimes(1);
    expect(location.path()).toBe('/employees/new');

    openSpy.mockReturnValue({ afterClosed: () => of(true) } as MatDialogRef<unknown, boolean>);
    await router.navigateByUrl('/access-denied');
    await fixture.whenStable();
    fixture.detectChanges();

    expect(location.path()).toBe('/access-denied');
    expect(title.getTitle()).toBe('Access denied | ACME Pay');
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent?.trim()).toBe(
      'Access denied',
    );
  });
});
