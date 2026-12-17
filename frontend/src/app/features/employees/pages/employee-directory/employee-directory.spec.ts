import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { convertToParamMap, provideRouter, Router } from '@angular/router';

import { AuthStore } from '../../../../core/auth/auth.store';
import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeDirectoryPage } from './employee-directory';

describe('EmployeeDirectoryPage', () => {
  let fixture: ComponentFixture<EmployeeDirectoryPage>;
  let component: EmployeeDirectoryPage;
  let httpMock: HttpTestingController;
  let directoryState: DirectoryStateService;
  let router: Router;

  beforeEach(async () => {
    vi.useFakeTimers();
    await TestBed.configureTestingModule({
      imports: [EmployeeDirectoryPage],
      providers: [
        provideRouter([{ path: 'employees', component: EmployeeDirectoryPage }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    }).compileComponents();

    const authStore = TestBed.inject(AuthStore);
    httpMock = TestBed.inject(HttpTestingController);
    directoryState = TestBed.inject(DirectoryStateService);
    router = TestBed.inject(Router);

    authStore.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });

    const catalogStore = TestBed.inject(CatalogStore);
    catalogStore.ensureLoaded().subscribe();
    httpMock.expectOne('/api/v1/catalogs').flush({
      countries: [
        { code: 'GB', label: 'United Kingdom' },
        { code: 'IN', label: 'India' },
        { code: 'US', label: 'United States' },
      ],
      currencies: [
        { code: 'GBP', label: 'British Pound' },
        { code: 'INR', label: 'Indian Rupee' },
        { code: 'USD', label: 'US Dollar' },
      ],
      departments: [{ code: 'ENG', label: 'Engineering' }],
    });

    fixture = TestBed.createComponent(EmployeeDirectoryPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
  });

  function flushInitialPage(): void {
    const req = httpMock.expectOne(
      (r) =>
        r.url === '/api/v1/employees' &&
        r.params.get('page') === '0' &&
        r.params.get('size') === '25',
    );
    req.flush({
      items: [
        {
          id: 'id-1',
          employeeCode: 'DEMO-00001',
          displayName: '100% Aarav Patel',
          country: 'IN',
          department: 'ENG',
          currency: 'INR',
          annualAmount: '600000.00',
          version: 1,
          createdAt: '2026-01-01T00:00:00Z',
          updatedAt: '2026-01-01T00:00:00Z',
        },
      ],
      page: 0,
      size: 25,
      totalElements: 10000,
      totalPages: 400,
      hasNext: true,
      hasPrevious: false,
    });
    fixture.detectChanges();
  }

  it('debounces literal search text, cancels stale reads via switchMap, and never writes q to URL', () => {
    flushInitialPage();
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelector('[data-testid="directory-count"]')
        ?.textContent?.trim(),
    ).toBe('1–1 of 10,000 employees');

    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    component.filterForm.controls.q.setValue('100%');
    vi.advanceTimersByTime(299);
    httpMock.expectNone((r) => r.params.get('q') === '100%');

    vi.advanceTimersByTime(1);
    const firstSearch = httpMock.expectOne((r) => r.params.get('q') === '100%');
    expect(navSpy).not.toHaveBeenCalled();

    component.filterForm.controls.q.setValue('Patel');
    vi.advanceTimersByTime(300);
    const secondSearch = httpMock.expectOne((r) => r.params.get('q') === 'Patel');
    expect(firstSearch.cancelled).toBe(true);

    secondSearch.flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
    });
    expect(directoryState.toPublicQueryParams()).toEqual({});
  });

  it('gates salary bounds and annualAmount sort behind currency and validates min <= max', () => {
    flushInitialPage();
    expect(component.filterForm.controls.minSalary.disabled).toBe(true);

    component.onSort('annualAmount');
    expect(directoryState.state().sort).toBe('employeeCode');

    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    component.onCurrencyChange('INR');
    httpMock
      .expectOne((r) => r.params.get('currency') === 'INR')
      .flush({
        items: [],
        page: 0,
        size: 25,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });

    expect(component.filterForm.controls.minSalary.enabled).toBe(true);

    component.onSort('annualAmount');
    httpMock
      .expectOne((r) => r.params.get('sort') === 'annualAmount')
      .flush({
        items: [],
        page: 0,
        size: 25,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });
    expect(directoryState.state().sort).toBe('annualAmount');

    // Invalid min > max must not trigger HTTP call.
    component.filterForm.controls.minSalary.setValue('900000.00');
    component.filterForm.controls.maxSalary.setValue('500000.00');
    vi.advanceTimersByTime(300);
    expect(component.salaryOrderError()).toContain('Minimum pay cannot exceed maximum pay');
    httpMock.expectNone((r) => r.params.has('minSalary'));

    // Clearing currency clears bounds and resets annualAmount sort to employeeCode.
    component.onCurrencyChange('');
    const resetReq = httpMock.expectOne(
      (r) =>
        r.url === '/api/v1/employees' &&
        !r.params.has('currency') &&
        r.params.get('sort') === 'employeeCode',
    );
    resetReq.flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
    });
    expect(component.filterForm.controls.minSalary.disabled).toBe(true);
    expect(directoryState.state().minSalary).toBe('');
    expect(directoryState.state().sort).toBe('employeeCode');
  });

  it('keeps filters interactive after API errors and allows retry', () => {
    const initialReq = httpMock.expectOne(
      '/api/v1/employees?page=0&size=25&sort=employeeCode&direction=ASC',
    );
    initialReq.flush({}, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();

    expect(component.error()).toContain('temporarily unavailable');
    component.retrySearch();
    flushInitialPage();
    expect(component.error()).toBeNull();
    expect(component.pageData()?.items.length).toBe(1);
  });

  it('combines filters, supports page size 10 and page reset, recovers out-of-range pages, and preserves state without leaking q', () => {
    flushInitialPage();
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    // Navigate to page 1 then switch page size to 10 (resets page back to 0).
    component.goToPage(1);
    httpMock
      .expectOne((r) => r.params.get('page') === '1' && r.params.get('size') === '25')
      .flush({
        items: [],
        page: 1,
        size: 25,
        totalElements: 50,
        totalPages: 2,
        hasNext: false,
        hasPrevious: true,
      });

    component.onPageSizeChange(10);
    const sizedReq = httpMock.expectOne(
      (r) => r.params.get('page') === '0' && r.params.get('size') === '10',
    );
    sizedReq.flush({
      items: [],
      page: 0,
      size: 10,
      totalElements: 50,
      totalPages: 5,
      hasNext: true,
      hasPrevious: false,
    });
    expect(directoryState.state().page).toBe(0);
    expect(directoryState.state().size).toBe(10);

    // Combine country, department, currency, and valid minSalary/maxSalary.
    component.onCountryChange('IN');
    httpMock
      .expectOne((r) => r.params.get('country') === 'IN')
      .flush({
        items: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });
    component.onDepartmentChange('ENG');
    httpMock
      .expectOne((r) => r.params.get('country') === 'IN' && r.params.get('department') === 'ENG')
      .flush({
        items: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });
    component.onCurrencyChange('INR');
    httpMock
      .expectOne((r) => r.params.get('currency') === 'INR')
      .flush({
        items: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });

    component.filterForm.controls.minSalary.setValue('600000.00');
    component.filterForm.controls.maxSalary.setValue('900000.00');
    vi.advanceTimersByTime(300);
    const rangeReq = httpMock.expectOne(
      (r) =>
        r.params.get('country') === 'IN' &&
        r.params.get('department') === 'ENG' &&
        r.params.get('currency') === 'INR' &&
        r.params.get('minSalary') === '600000.00' &&
        r.params.get('maxSalary') === '900000.00',
    );
    // Simulate out-of-range page response and verify recovery CTA.
    rangeReq.flush({
      items: [],
      page: 99,
      size: 10,
      totalElements: 20,
      totalPages: 2,
      hasNext: false,
      hasPrevious: true,
    });
    fixture.detectChanges();
    expect(component.isOutOfRangePage()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Go to last page');

    component.goToLastAvailablePage();
    httpMock
      .expectOne((r) => r.params.get('page') === '1')
      .flush({
        items: [],
        page: 1,
        size: 10,
        totalElements: 20,
        totalPages: 2,
        hasNext: false,
        hasPrevious: true,
      });

    // Public URL state excludes sensitive q and bounds while preserving non-sensitive codes.
    component.filterForm.controls.q.setValue('Aarav');
    vi.advanceTimersByTime(300);
    httpMock
      .expectOne((r) => r.params.get('q') === 'Aarav')
      .flush({
        items: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
        hasNext: false,
        hasPrevious: false,
      });

    const publicParams = directoryState.toPublicQueryParams();
    expect(publicParams).toEqual({
      country: 'IN',
      department: 'ENG',
      currency: 'INR',
      size: '10',
    });
    const restored = directoryState.syncFromQueryParams(convertToParamMap(publicParams));
    expect(restored.q).toBe('Aarav');
    expect(restored.minSalary).toBe('600000.00');

    component.clearAllFilters();
    httpMock.expectOne('/api/v1/employees?page=0&size=25&sort=employeeCode&direction=ASC').flush({
      items: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
    });
    expect(directoryState.state().country).toBe('');
    expect(directoryState.state().q).toBe('');
  });
});
