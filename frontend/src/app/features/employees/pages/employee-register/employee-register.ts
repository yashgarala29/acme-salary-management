import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';

import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';
import { HasUnsavedChanges } from '../../../../core/navigation/unsaved-changes.guard';
import { formatMoney, salaryAmountValidator } from '../../../../shared/money/decimal-money';
import { RegisterEmployeeRequest } from '../../models/employee.models';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeApiService } from '../../services/employee-api.service';

const EMPLOYEE_CODE_PATTERN = /^[A-Z0-9-]{1,20}$/;

function employeeCodeValidator(control: AbstractControl<string>): ValidationErrors | null {
  const normalized = (control.value ?? '').trim().toUpperCase();
  if (!normalized) {
    return { message: 'Employee code is required' };
  }
  if (!EMPLOYEE_CODE_PATTERN.test(normalized)) {
    return {
      message: 'Use 1–20 uppercase letters, digits, or hyphens (e.g. ENG-0042)',
    };
  }
  return null;
}

function displayNameValidator(control: AbstractControl<string>): ValidationErrors | null {
  const raw = control.value ?? '';
  if (raw.includes('\0')) {
    return { message: 'Display name contains unsupported characters' };
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return { message: 'Employee name is required' };
  }
  if ([...trimmed].length > 100) {
    return { message: 'Employee name must be at most 100 characters' };
  }
  return null;
}

function requiredCatalogValidator(label: string) {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    if (!control.value || !control.value.trim()) {
      return { message: `${label} is required` };
    }
    return null;
  };
}

@Component({
  selector: 'app-employee-register-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
  ],
  templateUrl: './employee-register.html',
  styleUrl: './employee-register.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmployeeRegisterPage implements HasUnsavedChanges {
  private readonly api = inject(EmployeeApiService);
  readonly catalogStore = inject(CatalogStore);
  readonly directoryState = inject(DirectoryStateService);
  private readonly router = inject(Router);

  readonly submitting = signal(false);
  readonly formError = signal<string | null>(null);
  readonly duplicateLookupCode = signal<string | null>(null);
  readonly uncertainLookupCode = signal<string | null>(null);
  private registrationCompleted = false;

  readonly form = new FormGroup({
    employeeCode: new FormControl('', {
      nonNullable: true,
      validators: [employeeCodeValidator],
    }),
    displayName: new FormControl('', {
      nonNullable: true,
      validators: [displayNameValidator],
    }),
    country: new FormControl('', {
      nonNullable: true,
      validators: [requiredCatalogValidator('Country')],
    }),
    department: new FormControl('', {
      nonNullable: true,
      validators: [requiredCatalogValidator('Department')],
    }),
    currency: new FormControl('', {
      nonNullable: true,
      validators: [requiredCatalogValidator('Currency')],
    }),
    annualAmount: new FormControl('', {
      nonNullable: true,
      validators: [salaryAmountValidator({ required: true })],
    }),
  });

  hasUnsavedChanges(): boolean {
    return !this.registrationCompleted && this.form.dirty;
  }

  normalizeEmployeeCodeOnBlur(): void {
    const control = this.form.controls.employeeCode;
    const normalized = control.value.trim().toUpperCase();
    if (normalized !== control.value) {
      control.setValue(normalized);
    }
  }

  onSubmit(): void {
    if (this.submitting()) {
      return;
    }

    this.formError.set(null);
    this.duplicateLookupCode.set(null);
    this.uncertainLookupCode.set(null);
    this.normalizeEmployeeCodeOnBlur();
    this.form.markAllAsTouched();

    if (this.form.invalid) {
      return;
    }

    const raw = this.form.getRawValue();
    const normalizedCode = raw.employeeCode.trim().toUpperCase();
    const payload: RegisterEmployeeRequest = {
      employeeCode: normalizedCode,
      displayName: raw.displayName.trim(),
      country: raw.country.trim(),
      department: raw.department.trim(),
      currency: raw.currency.trim(),
      annualAmount: raw.annualAmount.trim(),
    };

    this.submitting.set(true);
    this.api
      .registerEmployee(payload)
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: (created) => {
          this.registrationCompleted = true;
          this.form.markAsPristine();
          this.directoryState.markDirty();
          void this.router.navigate(['/employees', created.id], {
            state: {
              banner: `Employee ${created.employeeCode} (${created.displayName}) registered with opening pay ${formatMoney(created.annualAmount, created.currency)}.`,
            },
          });
        },
        error: (err: unknown) => {
          this.handleSubmitError(err, normalizedCode);
        },
      });
  }

  lookupExistingEmployee(code: string): void {
    this.registrationCompleted = true;
    this.form.markAsPristine();
    this.directoryState.lookupEmployeeCode(code);
    void this.router.navigate(['/employees']);
  }

  fieldError(name: keyof EmployeeRegisterPage['form']['controls']): string | null {
    const control = this.form.controls[name];
    if (!control.errors || (!control.touched && !control.dirty)) {
      return null;
    }
    return (control.errors['server'] ??
      control.errors['message'] ??
      control.errors['required'] ??
      control.errors['decimalFormat'] ??
      control.errors['salaryRange'] ??
      'Invalid value') as string;
  }

  private handleSubmitError(err: unknown, normalizedCode: string): void {
    const classified = classifyHttpError(err);

    if (classified.kind === 'conflict' || classified.code === 'DUPLICATE_EMPLOYEE_CODE') {
      const msg = classified.message || `Employee code "${normalizedCode}" is already registered.`;
      this.form.controls.employeeCode.setErrors({ server: msg });
      this.form.controls.employeeCode.markAsTouched();
      this.duplicateLookupCode.set(normalizedCode);
      this.formError.set(msg);
      return;
    }

    if (classified.kind === 'validation') {
      this.applyServerFieldErrors(classified.fieldErrors);
      this.formError.set(classified.message);
      return;
    }

    if (
      classified.kind === 'network' ||
      classified.kind === 'server' ||
      classified.kind === 'unavailable'
    ) {
      this.uncertainLookupCode.set(normalizedCode);
      this.formError.set(
        `${classified.message} The registration may or may not have saved — search for ${normalizedCode} before submitting again.`,
      );
      return;
    }

    this.formError.set(classified.message);
  }

  private applyServerFieldErrors(fieldErrors: Readonly<Record<string, string>>): void {
    for (const [key, msg] of Object.entries(fieldErrors)) {
      const control = this.form.get(key);
      if (control) {
        control.setErrors({ server: msg });
        control.markAsTouched();
      }
    }
  }
}
