import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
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
import { finalize } from 'rxjs';

import { classifyHttpError } from '../../../../core/http/http-error.util';
import { formatUtcTimestamp } from '../../../../shared/date/utc-format';
import {
  compareDecimalStrings,
  formatMinorUnits,
  formatMoney,
  parseSalaryMinorUnits,
  salaryAmountValidator,
} from '../../../../shared/money/decimal-money';
import { DecimalMoneyPipe } from '../../../../shared/pipes/decimal-money.pipe';
import { Employee, ReviseSalaryRequest } from '../../models/employee.models';
import { EmployeeApiService } from '../../services/employee-api.service';

interface RevisionConflictState {
  readonly originalVersion: number;
  readonly originalAmount: string;
  readonly latestEmployee: Employee;
  readonly proposedAmount: string;
  readonly proposedReason: string;
  readonly alreadySavedSameAmount: boolean;
}

function reasonValidator(control: AbstractControl<string>): ValidationErrors | null {
  const raw = control.value ?? '';
  if (raw.includes('\0')) {
    return { message: 'Reason contains unsupported characters' };
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return { message: 'Reason for change is required' };
  }
  if ([...trimmed].length > 240) {
    return { message: 'Reason for change must be at most 240 characters' };
  }
  return null;
}

@Component({
  selector: 'app-salary-revision-panel',
  imports: [
    ReactiveFormsModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    DecimalMoneyPipe,
  ],
  templateUrl: './salary-revision-panel.html',
  styleUrl: './salary-revision-panel.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SalaryRevisionPanel {
  private readonly api = inject(EmployeeApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly employee = input.required<Employee>();
  readonly employeeUpdated = output<Employee>();
  readonly revisionSaved = output<Employee>();
  readonly refreshHistoryRequested = output<void>();

  readonly editing = signal(false);
  readonly submitting = signal(false);
  readonly reconciling = signal(false);
  readonly baselineVersion = signal(0);
  readonly baselineAmount = signal('');
  readonly formError = signal<string | null>(null);
  readonly reconcileMessage = signal<string | null>(null);
  readonly conflict = signal<RevisionConflictState | null>(null);
  private readonly draftAmountSignal = signal('');

  readonly form = new FormGroup({
    annualAmount: new FormControl('', {
      nonNullable: true,
      validators: [
        salaryAmountValidator({ required: true }),
        (control: AbstractControl<string>): ValidationErrors | null => {
          const base = this.baselineAmount();
          const trimmed = (control.value ?? '').trim();
          if (!base || !trimmed || parseSalaryMinorUnits(trimmed) === null) {
            return null;
          }
          if (compareDecimalStrings(trimmed, base) === 0) {
            return {
              unchanged: 'Proposed annual base pay must differ from current pay',
            };
          }
          return null;
        },
      ],
    }),
    reason: new FormControl('', {
      nonNullable: true,
      validators: [reasonValidator],
    }),
  });

  readonly changePreview = computed(() => {
    if (!this.editing()) {
      return null;
    }
    const base = this.baselineAmount();
    const proposed = this.draftAmountSignal().trim();
    const baseMinor = parseSalaryMinorUnits(base);
    const proposedMinor = parseSalaryMinorUnits(proposed);
    if (baseMinor === null || proposedMinor === null || baseMinor === proposedMinor) {
      return null;
    }
    const diffMinor = proposedMinor - baseMinor;
    const isIncrease = diffMinor > 0n;
    const sign = isIncrease ? '+' : '-';
    const absDecimal = formatMinorUnits(diffMinor < 0n ? -diffMinor : diffMinor);
    const currency = this.employee().currency;
    return {
      direction: isIncrease ? ('Increase' as const) : ('Decrease' as const),
      deltaText: `${sign}${formatMoney(absDecimal, currency)}`,
      fromText: formatMoney(base, currency),
      toText: formatMoney(formatMinorUnits(proposedMinor), currency),
    };
  });

  constructor() {
    this.form.controls.annualAmount.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((value) => {
        this.draftAmountSignal.set(value);
      });
  }

  hasUnsavedChanges(): boolean {
    return this.editing() && (this.form.dirty || this.conflict() !== null);
  }

  startEditing(): void {
    const current = this.employee();
    this.baselineVersion.set(current.version);
    this.baselineAmount.set(current.annualAmount);
    this.conflict.set(null);
    this.formError.set(null);
    this.reconcileMessage.set(null);
    this.form.reset({ annualAmount: '', reason: '' });
    this.draftAmountSignal.set('');
    this.editing.set(true);
  }

  cancelEditing(): void {
    this.editing.set(false);
    this.conflict.set(null);
    this.formError.set(null);
    this.reconcileMessage.set(null);
    this.form.reset({ annualAmount: '', reason: '' });
    this.draftAmountSignal.set('');
  }

  onSubmit(): void {
    if (this.submitting() || this.conflict() !== null) {
      return;
    }

    this.formError.set(null);
    this.reconcileMessage.set(null);
    this.form.controls.annualAmount.updateValueAndValidity();
    this.form.markAllAsTouched();

    if (this.form.invalid) {
      return;
    }

    const current = this.employee();
    const raw = this.form.getRawValue();
    const payload: ReviseSalaryRequest = {
      annualAmount: raw.annualAmount.trim(),
      reason: raw.reason.trim(),
      expectedVersion: this.baselineVersion(),
    };

    this.submitting.set(true);
    this.api
      .reviseSalary(current.id, payload)
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: (updated) => {
          this.editing.set(false);
          this.conflict.set(null);
          this.formError.set(null);
          this.reconcileMessage.set(null);
          this.form.reset({ annualAmount: '', reason: '' });
          this.draftAmountSignal.set('');
          this.revisionSaved.emit(updated);
          this.employeeUpdated.emit(updated);
        },
        error: (err: unknown) => {
          this.handleSubmitError(err, payload);
        },
      });
  }

  adoptLatestVersion(): void {
    const currentConflict = this.conflict();
    if (!currentConflict) {
      return;
    }
    const latest = currentConflict.latestEmployee;
    this.baselineVersion.set(latest.version);
    this.baselineAmount.set(latest.annualAmount);
    this.conflict.set(null);
    this.formError.set(null);
    this.form.controls.annualAmount.updateValueAndValidity();
    this.form.controls.annualAmount.markAsTouched();
    this.employeeUpdated.emit(latest);
  }

  retryConflictFetch(): void {
    const raw = this.form.getRawValue();
    this.loadLatestForConflict({
      annualAmount: raw.annualAmount.trim(),
      reason: raw.reason.trim(),
      expectedVersion: this.baselineVersion(),
    });
  }

  controlError(name: 'annualAmount' | 'reason'): string | null {
    const control = this.form.controls[name];
    if (!control.errors || (!control.touched && !control.dirty)) {
      return null;
    }
    return (control.errors['server'] ??
      control.errors['message'] ??
      control.errors['required'] ??
      control.errors['decimalFormat'] ??
      control.errors['salaryRange'] ??
      control.errors['unchanged'] ??
      'Invalid value') as string;
  }

  formatUtc(iso: string): string {
    return formatUtcTimestamp(iso);
  }

  private handleSubmitError(err: unknown, payload: ReviseSalaryRequest): void {
    const classified = classifyHttpError(err);

    if (classified.kind === 'conflict' || classified.code === 'STALE_VERSION') {
      this.formError.set(
        classified.message ||
          'This employee was updated by another user while you were editing. Review the latest salary before saving.',
      );
      this.loadLatestForConflict(payload);
      return;
    }

    if (classified.kind === 'validation') {
      for (const [key, msg] of Object.entries(classified.fieldErrors)) {
        const control = this.form.get(key);
        if (control) {
          control.setErrors({ server: msg });
          control.markAsTouched();
        }
      }
      this.formError.set(classified.message);
      return;
    }

    if (
      classified.kind === 'network' ||
      classified.kind === 'server' ||
      classified.kind === 'unavailable'
    ) {
      this.formError.set(classified.message);
      this.reconcileAfterAmbiguousError(payload);
      return;
    }

    this.formError.set(classified.message);
  }

  private loadLatestForConflict(payload: ReviseSalaryRequest): void {
    const id = this.employee().id;
    this.reconciling.set(true);
    this.api
      .getEmployee(id)
      .pipe(finalize(() => this.reconciling.set(false)))
      .subscribe({
        next: (latestEmployee) => {
          this.refreshHistoryRequested.emit();
          const alreadySame =
            parseSalaryMinorUnits(payload.annualAmount) !== null &&
            compareDecimalStrings(payload.annualAmount, latestEmployee.annualAmount) === 0;
          this.conflict.set({
            originalVersion: payload.expectedVersion,
            originalAmount: this.baselineAmount(),
            latestEmployee,
            proposedAmount: payload.annualAmount,
            proposedReason: payload.reason,
            alreadySavedSameAmount: alreadySame,
          });
        },
        error: (fetchErr: unknown) => {
          const msg = classifyHttpError(fetchErr).message;
          this.reconcileMessage.set(`Could not fetch latest employee record: ${msg}`);
        },
      });
  }

  private reconcileAfterAmbiguousError(payload: ReviseSalaryRequest): void {
    const id = this.employee().id;
    this.reconciling.set(true);
    this.api
      .getEmployee(id)
      .pipe(finalize(() => this.reconciling.set(false)))
      .subscribe({
        next: (latestEmployee) => {
          this.refreshHistoryRequested.emit();
          this.employeeUpdated.emit(latestEmployee);
          if (latestEmployee.version > payload.expectedVersion) {
            this.baselineVersion.set(latestEmployee.version);
            this.baselineAmount.set(latestEmployee.annualAmount);
            this.form.controls.annualAmount.updateValueAndValidity();
            this.reconcileMessage.set(
              `Latest server state refreshed: ${latestEmployee.employeeCode} is now at v${latestEmployee.version} (${formatMoney(latestEmployee.annualAmount, latestEmployee.currency)}). Inspect the salary history below before deciding whether to submit again.`,
            );
          } else {
            this.reconcileMessage.set(
              `Server confirmed record is still at v${latestEmployee.version} (${formatMoney(latestEmployee.annualAmount, latestEmployee.currency)}). Your draft remains below; you can safely retry.`,
            );
          }
        },
        error: (fetchErr: unknown) => {
          const msg = classifyHttpError(fetchErr).message;
          this.reconcileMessage.set(
            `Could not verify whether your change was saved (${msg}). Refresh the page or inspect salary history before retrying.`,
          );
        },
      });
  }
}
