import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { AuthStore } from '../../../../core/auth/auth.store';
import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { DirectoryStateService } from '../../../employees/services/directory-state.service';
import { PaySummaryPage } from './pay-summary';

describe('PaySummaryPage', () => {
  let fixture: ComponentFixture<PaySummaryPage>;
  let component: PaySummaryPage;
  let httpMock: HttpTestingController;
  let directoryState: DirectoryStateService;
  let router: Router;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PaySummaryPage],
      providers: [
        provideRouter([{ path: 'employees', children: [] }]),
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

    TestBed.inject(CatalogStore).ensureLoaded().subscribe();
    httpMock.expectOne('/api/v1/catalogs').flush({
      countries: [{ code: 'IN', label: 'India' }],
      currencies: [
        { code: 'INR', label: 'Indian Rupee' },
        { code: 'USD', label: 'US Dollar' },
      ],
      departments: [{ code: 'ENG', label: 'Engineering' }],
    });

    fixture = TestBed.createComponent(PaySummaryPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('renders worked INR & isolated USD groups plus ultra-large totals without conversion or precision loss', () => {
    httpMock.expectOne('/api/v1/reports/pay-summary').flush({
      groups: [
        {
          currency: 'INR',
          employeeCount: 2,
          totalAnnualPay: '1620000.00',
          minAnnualPay: '720000.00',
          averageAnnualPay: '810000.00',
          maxAnnualPay: '900000.00',
        },
        {
          currency: 'USD',
          employeeCount: 1,
          totalAnnualPay: '99999999999999990.00',
          minAnnualPay: '99999999999999.99',
          averageAnnualPay: '99999999999999990.00',
          maxAnnualPay: '99999999999999.99',
        },
      ],
    });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-testid="report-headcount"]')?.textContent?.trim()).toBe(
      '3 employees in scope',
    );
    expect(host.querySelector('[data-testid="report-currencies"]')?.textContent?.trim()).toBe(
      '2 currencies represented',
    );
    expect(host.textContent).toContain('INR 1,620,000.00');
    expect(host.textContent).toContain('INR 810,000.00');
    expect(host.textContent).toContain('USD 99,999,999,999,999,990.00');
    expect(host.textContent).toContain('Headcount distribution by currency');
  });

  it('navigates View employees with currency scope while clearing prior directory search text', () => {
    directoryState.update({ q: 'stale search', minSalary: '100', currency: 'GBP' });
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    httpMock.expectOne('/api/v1/reports/pay-summary').flush({
      groups: [
        {
          currency: 'INR',
          employeeCount: 2,
          totalAnnualPay: '1620000.00',
          minAnnualPay: '720000.00',
          averageAnnualPay: '810000.00',
          maxAnnualPay: '900000.00',
        },
      ],
    });
    fixture.detectChanges();

    component.viewEmployeesForGroup({
      currency: 'INR',
      employeeCount: 2,
      totalAnnualPay: '1620000.00',
      minAnnualPay: '720000.00',
      averageAnnualPay: '810000.00',
      maxAnnualPay: '900000.00',
    });

    expect(directoryState.state().q).toBe('');
    expect(directoryState.state().minSalary).toBe('');
    expect(directoryState.state().currency).toBe('INR');
    expect(navSpy).toHaveBeenCalledWith(['/employees'], {
      queryParams: { currency: 'INR' },
    });
  });

  it('displays clear empty state when groups array is empty', () => {
    httpMock.expectOne('/api/v1/reports/pay-summary').flush({ groups: [] });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No compensation records match this scope.',
    );
  });

  it('forwards combined country, department, and currency filters and recovers from report errors via retry', () => {
    httpMock
      .expectOne('/api/v1/reports/pay-summary')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();

    expect(component.error()).toContain('temporarily unavailable');
    component.retry();
    httpMock.expectOne('/api/v1/reports/pay-summary').flush({ groups: [] });
    fixture.detectChanges();
    expect(component.error()).toBeNull();

    component.filterForm.setValue({ country: 'IN', department: 'ENG', currency: 'INR' });
    component.onFilterChange();

    const filteredReq = httpMock.expectOne(
      (r) =>
        r.url === '/api/v1/reports/pay-summary' &&
        r.params.get('country') === 'IN' &&
        r.params.get('department') === 'ENG' &&
        r.params.get('currency') === 'INR',
    );
    filteredReq.flush({
      groups: [
        {
          currency: 'INR',
          employeeCount: 1,
          totalAnnualPay: '720000.00',
          minAnnualPay: '720000.00',
          averageAnnualPay: '720000.00',
          maxAnnualPay: '720000.00',
        },
      ],
    });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('1 currency represented');
  });
});
