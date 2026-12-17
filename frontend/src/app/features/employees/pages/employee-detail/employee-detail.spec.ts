import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';

import { AuthStore } from '../../../../core/auth/auth.store';
import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { Employee } from '../../models/employee.models';
import { EmployeeDetailPage } from './employee-detail';

describe('EmployeeDetailPage, SalaryRevisionPanel, and SalaryHistorySection', () => {
  const empId = 'f7a1cfe5-cadc-4d6a-84b7-0946f6408e6e';
  const paramMap$ = new BehaviorSubject(convertToParamMap({ id: empId }));

  let fixture: ComponentFixture<EmployeeDetailPage>;
  let component: EmployeeDetailPage;
  let httpMock: HttpTestingController;

  const baseEmployee: Employee = {
    id: empId,
    employeeCode: 'ENG-001',
    displayName: 'Aarav Patel',
    country: 'IN',
    department: 'ENG',
    currency: 'INR',
    annualAmount: '600000.00',
    version: 1,
    createdAt: '2026-01-10T09:00:00Z',
    updatedAt: '2026-01-10T09:00:00Z',
  };

  beforeEach(async () => {
    paramMap$.next(convertToParamMap({ id: empId }));
    await TestBed.configureTestingModule({
      imports: [EmployeeDetailPage],
      providers: [
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { paramMap: paramMap$.asObservable() } },
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    }).compileComponents();

    const authStore = TestBed.inject(AuthStore);
    httpMock = TestBed.inject(HttpTestingController);

    authStore.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });

    TestBed.inject(CatalogStore).ensureLoaded().subscribe();
    httpMock.expectOne('/api/v1/catalogs').flush({
      countries: [{ code: 'IN', label: 'India' }],
      currencies: [{ code: 'INR', label: 'Indian Rupee' }],
      departments: [{ code: 'ENG', label: 'Engineering' }],
    });

    fixture = TestBed.createComponent(EmployeeDetailPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
  });

  function flushInitialLoad(): void {
    httpMock.expectOne(`/api/v1/employees/${empId}`).flush(baseEmployee);
    fixture.detectChanges();
    httpMock.expectOne(`/api/v1/employees/${empId}/salary-history?page=0&size=25`).flush({
      items: [
        {
          version: 1,
          previousAmount: null,
          newAmount: '600000.00',
          currency: 'INR',
          changeAmount: null,
          changePercentage: null,
          changeType: 'INITIAL',
          reason: 'Starting salary',
          changedBy: 'demo-seeder',
          changedAt: '2026-01-10T09:00:00Z',
        },
      ],
      page: 0,
      size: 25,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();
  }

  it('renders opening Starting salary with dashes and preserves backend changeType on -0.00%', () => {
    httpMock.expectOne(`/api/v1/employees/${empId}`).flush({ ...baseEmployee, version: 2 });
    fixture.detectChanges();
    httpMock.expectOne(`/api/v1/employees/${empId}/salary-history?page=0&size=25`).flush({
      items: [
        {
          version: 2,
          previousAmount: '600000.00',
          newAmount: '599999.99',
          currency: 'INR',
          changeAmount: '-0.01',
          changePercentage: '0.00',
          changeType: 'DECREASE',
          reason: 'Tiny rounding correction',
          changedBy: 'reviewer',
          changedAt: '2026-01-11T10:00:00Z',
        },
        {
          version: 1,
          previousAmount: null,
          newAmount: '600000.00',
          currency: 'INR',
          changeAmount: null,
          changePercentage: null,
          changeType: 'INITIAL',
          reason: 'Starting salary',
          changedBy: 'demo-seeder',
          changedAt: '2026-01-10T09:00:00Z',
        },
      ],
      page: 0,
      size: 25,
      totalElements: 2,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const text = host.textContent ?? '';
    expect(text).toContain('Starting salary');
    expect(text).toContain('Decrease');
    expect(text).toContain('-0.00%');
    expect(text).toContain('-INR 0.01');
    expect(text).toContain('2026-01-10 09:00:00 UTC');
  });

  it('rejects unchanged salary revision and keeps save success distinct from history refresh failures', () => {
    flushInitialLoad();
    const host = fixture.nativeElement as HTMLElement;
    const reviseBtn = Array.from(host.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Revise salary'),
    )!;
    reviseBtn.click();
    fixture.detectChanges();

    const amountInput = host.querySelector<HTMLInputElement>(
      'input[formControlName="annualAmount"]',
    )!;
    const reasonInput = host.querySelector<HTMLInputElement>('input[formControlName="reason"]')!;
    amountInput.value = '600000';
    amountInput.dispatchEvent(new Event('input'));
    reasonInput.value = 'Annual merit';
    reasonInput.dispatchEvent(new Event('input'));

    const submitBtn = Array.from(host.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Save revision'),
    )!;
    submitBtn.click();
    fixture.detectChanges();
    httpMock.expectNone(`/api/v1/employees/${empId}/salary-revisions`);

    amountInput.value = '720000.00';
    amountInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(host.textContent).toContain('+INR 120,000.00');

    submitBtn.click();
    const postReq = httpMock.expectOne(`/api/v1/employees/${empId}/salary-revisions`);
    expect(postReq.request.body).toEqual({
      annualAmount: '720000.00',
      reason: 'Annual merit',
      expectedVersion: 1,
    });
    postReq.flush({
      ...baseEmployee,
      annualAmount: '720000.00',
      version: 2,
      updatedAt: '2026-02-01T12:00:00Z',
    });
    fixture.detectChanges();

    // Even if history refresh fails independently, the saved salary and banner remain green.
    httpMock
      .expectOne(`/api/v1/employees/${empId}/salary-history?page=0&size=25`)
      .flush({}, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();

    expect(component.employee()?.annualAmount).toBe('720000.00');
    expect(component.successBanner()).toContain('INR 720,000.00');
    expect(host.textContent).toContain('Could not load salary history');
    expect(host.textContent).toContain('Retry history');
  });

  it('requires explicit review and adoption before retrying after 409 STALE_VERSION', () => {
    flushInitialLoad();
    const host = fixture.nativeElement as HTMLElement;
    const reviseBtn = Array.from(host.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Revise salary'),
    )!;
    reviseBtn.click();
    fixture.detectChanges();

    const amountInput = host.querySelector<HTMLInputElement>(
      'input[formControlName="annualAmount"]',
    )!;
    const reasonInput = host.querySelector<HTMLInputElement>('input[formControlName="reason"]')!;
    amountInput.value = '750000.00';
    amountInput.dispatchEvent(new Event('input'));
    reasonInput.value = 'Promotion adjustment';
    reasonInput.dispatchEvent(new Event('input'));

    const submitBtn = Array.from(host.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Save revision'),
    )!;
    submitBtn.click();

    httpMock
      .expectOne(`/api/v1/employees/${empId}/salary-revisions`)
      .flush(
        { code: 'STALE_VERSION', message: 'Record version mismatch', fieldErrors: {} },
        { status: 409, statusText: 'Conflict' },
      );

    // Loads latest record and refreshes history cleanly.
    httpMock.expectOne(`/api/v1/employees/${empId}`).flush({
      ...baseEmployee,
      annualAmount: '720000.00',
      version: 2,
      updatedAt: '2026-02-01T12:00:00Z',
    });
    fixture.detectChanges();
    httpMock.expectOne(`/api/v1/employees/${empId}/salary-history?page=0&size=25`).flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 2,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    // Proposed values are preserved and Save button stays locked until explicit Adopt click.
    expect(amountInput.value).toBe('750000.00');
    expect(reasonInput.value).toBe('Promotion adjustment');
    expect(submitBtn.disabled).toBe(true);
    expect(host.textContent).toContain('Review concurrent salary change before saving');
    expect(host.textContent).toContain('INR 600,000.00');
    expect(host.textContent).toContain('INR 720,000.00');

    const adoptBtn = Array.from(host.querySelectorAll('button')).find((b) =>
      b.textContent?.includes('Adopt latest version (v2)'),
    )!;
    adoptBtn.click();
    fixture.detectChanges();

    expect(submitBtn.disabled).toBe(false);
    submitBtn.click();
    const retryPost = httpMock.expectOne(`/api/v1/employees/${empId}/salary-revisions`);
    expect(retryPost.request.body).toEqual({
      annualAmount: '750000.00',
      reason: 'Promotion adjustment',
      expectedVersion: 2,
    });
    retryPost.flush({
      ...baseEmployee,
      annualAmount: '750000.00',
      version: 3,
      updatedAt: '2026-02-02T12:00:00Z',
    });
    fixture.detectChanges();
    httpMock.expectOne(`/api/v1/employees/${empId}/salary-history?page=0&size=25`).flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 3,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
  });
});
