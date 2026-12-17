import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';

import { AuthStore } from '../../../../core/auth/auth.store';
import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../../../../core/config/api.config';
import { Employee } from '../../models/employee.models';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeEditPage } from './employee-edit';

describe('EmployeeEditPage', () => {
  const employee: Employee = {
    id: 'employee-1',
    employeeCode: 'EMP-1',
    displayName: 'Employee',
    country: 'IN',
    department: 'ENG',
    currency: 'INR',
    annualAmount: '99999999999999.99',
    version: 1,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
  let fixture: ComponentFixture<EmployeeEditPage>;
  let component: EmployeeEditPage;
  let http: HttpTestingController;
  let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let router: Router;

  beforeEach(async () => {
    params = new BehaviorSubject(convertToParamMap({ id: employee.id }));
    await TestBed.configureTestingModule({
      imports: [EmployeeEditPage],
      providers: [
        provideRouter([{ path: 'employees/:id', children: [] }]),
        { provide: ActivatedRoute, useValue: { paramMap: params.asObservable() } },
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    TestBed.inject(AuthStore).login({ username: 'reviewer', password: 'fixture' }).subscribe();
    http
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'fixture-token', tokenType: 'Bearer', expiresIn: 900 });
    http.expectOne('/api/v1/session').flush({ actor: 'reviewer' });
    TestBed.inject(CatalogStore).ensureLoaded().subscribe();
    http.expectOne('/api/v1/catalogs').flush({
      countries: [
        { code: 'IN', label: 'India' },
        { code: 'US', label: 'United States' },
        { code: 'GB', label: 'United Kingdom' },
      ],
      currencies: [{ code: 'INR', label: 'Indian Rupee' }],
      departments: [
        { code: 'ENG', label: 'Engineering' },
        { code: 'OPS', label: 'Operations' },
      ],
    });
    fixture = TestBed.createComponent(EmployeeEditPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  function load(): void {
    http.expectOne('/api/v1/employees/employee-1').flush(employee);
    fixture.detectChanges();
  }

  function draft(): void {
    component.form.setValue({ displayName: ' New name ', country: 'US', department: 'OPS' });
    component.form.markAsDirty();
  }

  it('loads the editable profile and leaves code, currency and salary outside the form', () => {
    load();
    expect(component.form.getRawValue()).toEqual({
      displayName: 'Employee',
      country: 'IN',
      department: 'ENG',
    });
    expect(component.hasUnsavedChanges()).toBe(false);
    expect(fixture.nativeElement.textContent).toContain('EMP-1');
    expect(component.form.get('annualAmount')).toBeNull();
    expect(component.form.get('currency')).toBeNull();
    expect(component.form.get('employeeCode')).toBeNull();
  });

  it('saves once with the captured version, invalidates the directory and bypasses the dirty guard after success', () => {
    load();
    draft();
    const dirty = vi.spyOn(TestBed.inject(DirectoryStateService), 'markDirty');
    const navigate = vi.spyOn(router, 'navigate').mockImplementation(() => {
      expect(component.hasUnsavedChanges()).toBe(false);
      return Promise.resolve(true);
    });
    component.onSubmit();
    component.onSubmit();
    expect(component.form.disabled).toBe(true);
    const request = http.expectOne('/api/v1/employees/employee-1/profile');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      displayName: 'New name',
      country: 'US',
      department: 'OPS',
      expectedVersion: 1,
    });
    expect(component.hasUnsavedChanges()).toBe(true);
    request.flush({
      ...employee,
      displayName: 'New name',
      country: 'US',
      department: 'OPS',
      version: 2,
    });
    expect(dirty).toHaveBeenCalledOnce();
    expect(navigate).toHaveBeenCalledWith(['/employees', 'employee-1'], expect.any(Object));
    expect(component.submitting()).toBe(false);
    expect(component.form.enabled).toBe(true);
  });

  it('validates names by Unicode code point and prevents invalid submissions', () => {
    load();
    for (const name of ['  ', 'Name\0bad', '𠮷'.repeat(101)]) {
      component.form.controls.displayName.setValue(name);
      component.onSubmit();
      expect(component.fieldError('displayName')).toBeTruthy();
      http.expectNone('/api/v1/employees/employee-1/profile');
    }
    component.form.controls.displayName.setValue('𠮷'.repeat(100));
    expect(component.form.valid).toBe(true);
    component.form.controls.country.setValue('');
    component.onSubmit();
    expect(component.fieldError('country')).toContain('required');
    http.expectNone('/api/v1/employees/employee-1/profile');
  });

  it('maps server validation errors to fields and keeps the draft dirty', () => {
    load();
    draft();
    component.onSubmit();
    http.expectOne('/api/v1/employees/employee-1/profile').flush(
      {
        code: 'VALIDATION',
        message: 'Invalid employee request',
        fieldErrors: { department: 'Choose an existing department' },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    expect(component.fieldError('department')).toContain('existing department');
    expect(component.form.controls.displayName.value).toBe(' New name ');
    expect(component.hasUnsavedChanges()).toBe(true);
  });

  it('preserves a conflicted draft and requires explicit review before retrying the newer version', () => {
    load();
    draft();
    component.onSubmit();
    http
      .expectOne('/api/v1/employees/employee-1/profile')
      .flush(
        { code: 'STALE_VERSION', message: 'Reload', fieldErrors: {} },
        { status: 409, statusText: 'Conflict' },
      );
    const latest = { ...employee, displayName: 'Other HR update', country: 'GB', version: 2 };
    http.expectOne('/api/v1/employees/employee-1').flush(latest);
    expect(component.needsReview()).toBe(true);
    expect(component.employee()?.version).toBe(1);
    expect(component.form.controls.displayName.value).toBe(' New name ');
    component.onSubmit();
    http.expectNone('/api/v1/employees/employee-1/profile');
    component.keepDraftWithLatestVersion();
    expect(component.employee()?.version).toBe(2);
    expect(component.form.controls.displayName.value).toBe(' New name ');
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    component.onSubmit();
    const retry = http.expectOne('/api/v1/employees/employee-1/profile');
    expect(retry.request.body.expectedVersion).toBe(2);
    retry.flush({ ...latest, displayName: 'New name', version: 3 });
  });

  it.each([0, 500, 503])(
    'requires reconciliation after ambiguous HTTP %s without silently resubmitting',
    (status) => {
      load();
      draft();
      component.onSubmit();
      const save = http.expectOne('/api/v1/employees/employee-1/profile');
      if (status === 0) save.error(new ProgressEvent('network'));
      else save.flush({}, { status, statusText: 'Server Error' });
      http.expectOne('/api/v1/employees/employee-1').flush({ ...employee, version: 2 });
      expect(component.needsReview()).toBe(true);
      expect(component.form.controls.displayName.value).toBe(' New name ');
      component.onSubmit();
      http.expectNone('/api/v1/employees/employee-1/profile');
    },
  );

  it('keeps the save blocked if reconciliation fails and supports reloading or discarding the draft', () => {
    load();
    draft();
    component.onSubmit();
    http
      .expectOne('/api/v1/employees/employee-1/profile')
      .flush({}, { status: 409, statusText: 'Conflict' });
    http
      .expectOne('/api/v1/employees/employee-1')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    expect(component.needsReview()).toBe(true);
    component.refreshLatest();
    http.expectOne('/api/v1/employees/employee-1').flush({ ...employee, version: 2 });
    component.reload();
    http
      .expectOne('/api/v1/employees/employee-1')
      .flush({ ...employee, displayName: 'Current', version: 2 });
    expect(component.form.controls.displayName.value).toBe('Current');
    expect(component.needsReview()).toBe(false);
    expect(component.hasUnsavedChanges()).toBe(false);
  });

  it('handles initial loading failure and retry', () => {
    http
      .expectOne('/api/v1/employees/employee-1')
      .flush({}, { status: 404, statusText: 'Not Found' });
    expect(component.loading()).toBe(false);
    expect(component.loadError()).toBeTruthy();
    component.reload();
    load();
    expect(component.loadError()).toBeNull();
  });

  it('cancels obsolete loads when navigating to another employee', () => {
    const stale = http.expectOne('/api/v1/employees/employee-1');
    params.next(convertToParamMap({ id: 'employee-2' }));
    expect(stale.cancelled).toBe(true);
    http
      .expectOne('/api/v1/employees/employee-2')
      .flush({ ...employee, id: 'employee-2', displayName: 'Second' });
    expect(component.employee()?.id).toBe('employee-2');
    expect(component.form.controls.displayName.value).toBe('Second');
  });

  it('ignores a pending save after leaving that employee route', () => {
    load();
    draft();
    component.onSubmit();
    const oldSave = http.expectOne('/api/v1/employees/employee-1/profile');
    const navigate = vi.spyOn(router, 'navigate');
    params.next(convertToParamMap({ id: 'employee-2' }));
    expect(oldSave.cancelled).toBe(true);
    http.expectOne('/api/v1/employees/employee-2').flush({ ...employee, id: 'employee-2' });
    expect(navigate).not.toHaveBeenCalled();
  });
});
