import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, finalize, map, of, startWith, Subject, switchMap, takeUntil, tap } from 'rxjs';

import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';
import { HasUnsavedChanges } from '../../../../core/navigation/unsaved-changes.guard';
import { Employee } from '../../models/employee.models';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeApiService } from '../../services/employee-api.service';
import {
  displayNameValidator,
  requiredCatalogValidator,
} from '../../validators/employee-profile.validators';

@Component({
  selector: 'app-employee-edit-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
  ],
  templateUrl: './employee-edit.html',
  styleUrl: './employee-edit.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmployeeEditPage implements OnInit, HasUnsavedChanges {
  private readonly api = inject(EmployeeApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly directoryState = inject(DirectoryStateService);
  readonly catalogStore = inject(CatalogStore);
  readonly employee = signal<Employee | null>(null);
  readonly loading = signal(true);
  readonly loadError = signal<string | null>(null);
  readonly submitting = signal(false);
  readonly formError = signal<string | null>(null);
  readonly needsReview = signal(false);
  readonly latest = signal<Employee | null>(null);
  readonly refreshing = signal(false);
  private readonly reload$ = new Subject<void>();
  private readonly routeChanged$ = new Subject<void>();
  private saved = false;

  readonly form = new FormGroup({
    displayName: new FormControl('', { nonNullable: true, validators: [displayNameValidator] }),
    country: new FormControl('', {
      nonNullable: true,
      validators: [requiredCatalogValidator('Country')],
    }),
    department: new FormControl('', {
      nonNullable: true,
      validators: [requiredCatalogValidator('Department')],
    }),
  });

  ngOnInit(): void {
    this.catalogStore
      .ensureLoaded()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ error: () => void 0 });
    this.route.paramMap
      .pipe(
        tap(() => this.routeChanged$.next()),
        switchMap((params) =>
          this.reload$.pipe(
            startWith(undefined),
            switchMap(() => {
              this.loading.set(true);
              this.loadError.set(null);
              return this.api.getEmployee(params.get('id') ?? '').pipe(
                map((employee) => ({ employee, error: null })),
                catchError((err: unknown) =>
                  of({ employee: null, error: classifyHttpError(err).message }),
                ),
              );
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(({ employee, error }) => {
        this.loading.set(false);
        this.employee.set(employee);
        this.loadError.set(error);
        if (employee) {
          this.saved = false;
          this.form.reset({
            displayName: employee.displayName,
            country: employee.country,
            department: employee.department,
          });
          this.needsReview.set(false);
          this.latest.set(null);
          this.formError.set(null);
        }
      });
  }

  hasUnsavedChanges(): boolean {
    return !this.saved && (this.submitting() || this.form.dirty);
  }

  reload(): void {
    this.reload$.next();
  }

  onSubmit(): void {
    const employee = this.employee();
    if (!employee || this.submitting() || this.needsReview() || this.loading()) return;
    this.form.markAllAsTouched();
    if (this.form.invalid || this.catalogStore.loading() || this.catalogStore.error()) return;
    this.formError.set(null);
    const draft = this.form.getRawValue();
    this.submitting.set(true);
    this.form.disable({ emitEvent: false });
    this.api
      .updateEmployeeProfile(employee.id, {
        displayName: draft.displayName.trim(),
        country: draft.country,
        department: draft.department,
        expectedVersion: employee.version,
      })
      .pipe(
        takeUntil(this.routeChanged$),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          if (this.form.disabled) this.form.enable({ emitEvent: false });
          this.submitting.set(false);
        }),
      )
      .subscribe({
        next: (updated) => {
          this.saved = true;
          this.form.markAsPristine();
          this.directoryState.markDirty();
          void this.router.navigate(['/employees', updated.id], {
            state: { banner: `Employee details saved for ${updated.displayName}.` },
          });
        },
        error: (err: unknown) => {
          this.form.enable({ emitEvent: false });
          const failure = classifyHttpError(err);
          this.formError.set(failure.message);
          if (failure.kind === 'validation') {
            for (const [key, message] of Object.entries(failure.fieldErrors)) {
              const control = this.form.get(key);
              control?.setErrors({ server: message });
              control?.markAsTouched();
            }
          } else if (['conflict', 'network', 'server', 'unavailable'].includes(failure.kind)) {
            this.needsReview.set(true);
            this.refreshLatest();
          }
        },
      });
  }

  refreshLatest(): void {
    const employee = this.employee();
    if (!employee || this.refreshing()) return;
    this.refreshing.set(true);
    this.latest.set(null);
    this.api
      .getEmployee(employee.id)
      .pipe(
        takeUntil(this.routeChanged$),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.refreshing.set(false)),
      )
      .subscribe({
        next: (latest) => this.latest.set(latest),
        error: (err: unknown) =>
          this.formError.set(`Could not load the latest record. ${classifyHttpError(err).message}`),
      });
  }

  keepDraftWithLatestVersion(): void {
    const latest = this.latest();
    if (!latest) return;
    this.employee.set(latest);
    this.latest.set(null);
    this.needsReview.set(false);
    this.formError.set(null);
  }

  fieldError(name: keyof EmployeeEditPage['form']['controls']): string | null {
    const control = this.form.controls[name];
    if (!control.errors || (!control.touched && !control.dirty)) return null;
    return (control.errors['server'] ?? control.errors['message'] ?? 'Invalid value') as string;
  }
}
