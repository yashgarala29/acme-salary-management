import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { AuthStore } from '../../../../core/auth/auth.store';
import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeRegisterPage } from './employee-register';

describe('EmployeeRegisterPage', () => {
  let fixture: ComponentFixture<EmployeeRegisterPage>;
  let component: EmployeeRegisterPage;
  let httpMock: HttpTestingController;
  let directoryState: DirectoryStateService;
  let router: Router;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EmployeeRegisterPage],
      providers: [
        provideRouter([
          { path: 'employees', children: [] },
          { path: 'employees/:id', children: [] },
        ]),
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

    fixture = TestBed.createComponent(EmployeeRegisterPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('validates decimal scale without rounding and keeps country independent of currency', () => {
    component.form.setValue({
      employeeCode: ' eng-77 ',
      displayName: 'Priya Shah',
      country: 'IN',
      department: 'ENG',
      currency: 'USD',
      annualAmount: '123.456',
    });
    component.form.markAllAsTouched();
    expect(component.form.valid).toBe(false);
    expect(component.fieldError('annualAmount')).toContain('2 decimal places');

    component.form.controls.annualAmount.setValue('99999999999999.99');
    expect(component.form.valid).toBe(true);
    expect(component.form.controls.currency.value).toBe('USD');
  });

  it('normalizes code, maps duplicate 409 onto employeeCode, prevents double submit, and navigates on 201', () => {
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    component.form.setValue({
      employeeCode: ' eng-009 ',
      displayName: '  Riya Sharma  ',
      country: 'IN',
      department: 'ENG',
      currency: 'USD',
      annualAmount: '85000.50',
    });

    component.onSubmit();
    // Second submit while request is in flight must be ignored.
    component.onSubmit();

    const firstPost = httpMock.expectOne('/api/v1/employees');
    expect(firstPost.request.body).toEqual({
      employeeCode: 'ENG-009',
      displayName: 'Riya Sharma',
      country: 'IN',
      department: 'ENG',
      currency: 'USD',
      annualAmount: '85000.50',
    });
    firstPost.flush(
      { code: 'DUPLICATE_EMPLOYEE_CODE', message: 'Employee code already exists', fieldErrors: {} },
      { status: 409, statusText: 'Conflict' },
    );

    expect(component.fieldError('employeeCode')).toContain('already exists');
    expect(component.duplicateLookupCode()).toBe('ENG-009');

    // Retry with new code succeeds.
    component.form.controls.employeeCode.setValue('eng-010');
    component.onSubmit();
    const okPost = httpMock.expectOne('/api/v1/employees');
    okPost.flush(
      {
        id: 'uuid-10',
        employeeCode: 'ENG-010',
        displayName: 'Riya Sharma',
        country: 'IN',
        department: 'ENG',
        currency: 'USD',
        annualAmount: '85000.50',
        version: 1,
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
      },
      { status: 201, statusText: 'Created' },
    );

    expect(component.hasUnsavedChanges()).toBe(false);
    expect(navSpy).toHaveBeenCalledWith(['/employees', 'uuid-10'], expect.any(Object));
  });

  it('offers directory lookup on uncertain server errors and keeps form fields intact', () => {
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    component.form.setValue({
      employeeCode: 'ENG-503',
      displayName: 'Neha Desai',
      country: 'IN',
      department: 'ENG',
      currency: 'INR',
      annualAmount: '600000.00',
    });

    component.onSubmit();
    httpMock
      .expectOne('/api/v1/employees')
      .flush({}, { status: 503, statusText: 'Service Unavailable' });

    expect(component.uncertainLookupCode()).toBe('ENG-503');
    expect(component.form.controls.displayName.value).toBe('Neha Desai');

    component.lookupExistingEmployee('ENG-503');
    expect(directoryState.state().q).toBe('ENG-503');
    expect(navSpy).toHaveBeenCalledWith(['/employees']);
  });

  it('rejects zero, negative, scientific salary values, invalid codes, and oversized names while tracking unsaved changes', () => {
    expect(component.hasUnsavedChanges()).toBe(false);
    component.form.markAsDirty();
    expect(component.hasUnsavedChanges()).toBe(true);

    component.form.setValue({
      employeeCode: 'bad code!',
      displayName: 'A'.repeat(101),
      country: '',
      department: '',
      currency: '',
      annualAmount: '0.00',
    });
    component.form.markAllAsTouched();

    expect(component.fieldError('employeeCode')).toContain('uppercase letters');
    expect(component.fieldError('displayName')).toContain('100 characters');
    expect(component.fieldError('country')).toContain('Country is required');
    expect(component.fieldError('annualAmount')).toContain('0.01');

    for (const invalidPay of ['-10.00', '1e6', 'abc']) {
      component.form.controls.annualAmount.setValue(invalidPay);
      expect(component.form.controls.annualAmount.valid).toBe(false);
    }
    component.form.controls.annualAmount.setValue('0.01');
    expect(component.form.controls.annualAmount.valid).toBe(true);
  });
});
