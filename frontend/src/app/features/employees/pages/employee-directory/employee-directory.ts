import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  OnInit,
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
import { MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  catchError,
  debounceTime,
  distinctUntilChanged,
  map,
  merge,
  of,
  Subject,
  switchMap,
} from 'rxjs';

import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';
import { PageResponse } from '../../../../core/http/pagination.model';
import {
  compareDecimalStrings,
  formatMoney,
  parseSalaryMinorUnits,
  salaryAmountValidator,
} from '../../../../shared/money/decimal-money';
import { DecimalMoneyPipe } from '../../../../shared/pipes/decimal-money.pipe';
import {
  Employee,
  EmployeeSearchParams,
  EmployeeSortField,
  SortDirection,
} from '../../models/employee.models';
import {
  DirectoryStateSnapshot,
  DirectoryStateService,
} from '../../services/directory-state.service';
import { EmployeeApiService } from '../../services/employee-api.service';

interface ActiveFilterPill {
  readonly key: 'q' | 'country' | 'department' | 'currency' | 'minSalary' | 'maxSalary';
  readonly label: string;
}

const integerCountFormatter = new Intl.NumberFormat('en-US');

function salaryRangeCrossValidator(group: AbstractControl): ValidationErrors | null {
  const minControl = group.get('minSalary');
  const maxControl = group.get('maxSalary');
  if (!minControl || !maxControl) {
    return null;
  }
  const minRaw = (minControl.value as string | null)?.trim() ?? '';
  const maxRaw = (maxControl.value as string | null)?.trim() ?? '';
  if (!minRaw || !maxRaw) {
    return null;
  }
  if (parseSalaryMinorUnits(minRaw) === null || parseSalaryMinorUnits(maxRaw) === null) {
    return null;
  }
  if (compareDecimalStrings(minRaw, maxRaw) > 0) {
    return { salaryOrder: 'Minimum pay cannot exceed maximum pay' };
  }
  return null;
}

@Component({
  selector: 'app-employee-directory-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    DecimalMoneyPipe,
  ],
  templateUrl: './employee-directory.html',
  styleUrl: './employee-directory.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmployeeDirectoryPage implements OnInit {
  private readonly api = inject(EmployeeApiService);
  readonly catalogStore = inject(CatalogStore);
  readonly directoryState = inject(DirectoryStateService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly reloadTrigger$ = new Subject<DirectoryStateSnapshot>();
  private initialized = false;
  private syncingControls = false;
  private lastHandledRefreshVersion = -1;

  readonly pageData = signal<PageResponse<Employee> | null>(null);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly state = this.directoryState.state;

  readonly filterForm = new FormGroup(
    {
      q: new FormControl('', { nonNullable: true }),
      country: new FormControl('', { nonNullable: true }),
      department: new FormControl('', { nonNullable: true }),
      currency: new FormControl('', { nonNullable: true }),
      minSalary: new FormControl(
        { value: '', disabled: true },
        { nonNullable: true, validators: [salaryAmountValidator({ required: false })] },
      ),
      maxSalary: new FormControl(
        { value: '', disabled: true },
        { nonNullable: true, validators: [salaryAmountValidator({ required: false })] },
      ),
    },
    { validators: [salaryRangeCrossValidator] },
  );

  readonly hasCurrencySelected = computed(() => this.state().currency.length > 0);

  readonly rangeSummary = computed(() => {
    const data = this.pageData();
    if (!data) {
      return '';
    }
    if (data.totalElements === 0) {
      return '0 employees';
    }
    if (data.items.length === 0) {
      return `${integerCountFormatter.format(data.totalElements)} employees`;
    }
    const start = data.page * data.size + 1;
    const end = data.page * data.size + data.items.length;
    const noun = data.totalElements === 1 ? 'employee' : 'employees';
    return `${integerCountFormatter.format(start)}–${integerCountFormatter.format(end)} of ${integerCountFormatter.format(data.totalElements)} ${noun}`;
  });

  readonly activeFilterPills = computed<readonly ActiveFilterPill[]>(() => {
    const current = this.state();
    const pills: ActiveFilterPill[] = [];
    if (current.q.trim()) {
      pills.push({ key: 'q', label: `Search: "${current.q.trim()}"` });
    }
    if (current.country) {
      pills.push({
        key: 'country',
        label: `Country: ${this.catalogStore.countryLabel(current.country)}`,
      });
    }
    if (current.department) {
      pills.push({
        key: 'department',
        label: `Department: ${this.catalogStore.departmentLabel(current.department)}`,
      });
    }
    if (current.currency) {
      pills.push({
        key: 'currency',
        label: `Currency: ${current.currency}`,
      });
      if (current.minSalary.trim()) {
        pills.push({
          key: 'minSalary',
          label: `Min pay: ${formatMoney(current.minSalary.trim(), current.currency, current.minSalary.trim())}`,
        });
      }
      if (current.maxSalary.trim()) {
        pills.push({
          key: 'maxSalary',
          label: `Max pay: ${formatMoney(current.maxSalary.trim(), current.currency, current.maxSalary.trim())}`,
        });
      }
    }
    return pills;
  });

  readonly isOutOfRangePage = computed(() => {
    const data = this.pageData();
    return Boolean(data && data.totalElements > 0 && data.items.length === 0);
  });

  readonly pageSizeOptions = [10, 25, 50, 100] as const;

  constructor() {
    this.setupSearchPipeline();
    this.setupFormStreams();

    effect(() => {
      const version = this.directoryState.refreshVersion();
      if (this.initialized && version !== this.lastHandledRefreshVersion) {
        this.lastHandledRefreshVersion = version;
        this.triggerSearch(this.directoryState.state());
      }
    });
  }

  ngOnInit(): void {
    this.lastHandledRefreshVersion = this.directoryState.refreshVersion();

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((paramMap) => {
      const synced = this.initialized
        ? paramMap.keys.length === 0
          ? this.directoryState.update({
              country: '',
              department: '',
              currency: '',
              page: 0,
              size: 25,
              sort: 'employeeCode',
              direction: 'ASC',
            })
          : this.directoryState.syncFromQueryParams(paramMap)
        : this.directoryState.syncFromQueryParams(paramMap);

      this.applyStateToControls(synced);
      if (!this.initialized) {
        this.initialized = true;
        const publicParams = this.directoryState.toPublicQueryParams(synced);
        if (paramMap.keys.length === 0 && Object.keys(publicParams).length > 0) {
          void this.router.navigate([], {
            relativeTo: this.route,
            queryParams: publicParams,
            replaceUrl: true,
          });
        }
      }
      this.triggerSearch(synced);
    });
  }

  onCountryChange(value: string): void {
    this.updateCriteria({ country: value, page: 0 }, true);
  }

  onDepartmentChange(value: string): void {
    this.updateCriteria({ department: value, page: 0 }, true);
  }

  onCurrencyChange(value: string): void {
    const partial: Partial<DirectoryStateSnapshot> = value
      ? { currency: value, page: 0 }
      : {
          currency: '',
          minSalary: '',
          maxSalary: '',
          sort: this.state().sort === 'annualAmount' ? 'employeeCode' : this.state().sort,
          page: 0,
        };
    const next = this.directoryState.update(partial);
    this.applyStateToControls(next);
    this.syncPublicQueryParams(next, false);
    this.triggerSearch(next);
  }

  onSort(field: EmployeeSortField): void {
    if (field === 'annualAmount' && !this.hasCurrencySelected()) {
      return;
    }
    const current = this.state();
    let direction: SortDirection = 'ASC';
    if (current.sort === field) {
      direction = current.direction === 'ASC' ? 'DESC' : 'ASC';
    }
    this.updateCriteria({ sort: field, direction, page: 0 }, true);
  }

  ariaSort(field: EmployeeSortField): 'ascending' | 'descending' | 'none' {
    const current = this.state();
    if (current.sort !== field) {
      return 'none';
    }
    return current.direction === 'ASC' ? 'ascending' : 'descending';
  }

  onPageSizeChange(rawSize: number): void {
    this.updateCriteria({ size: rawSize, page: 0 }, true);
  }

  goToPage(page: number): void {
    if (page < 0) {
      return;
    }
    this.updateCriteria({ page }, true);
  }

  goToLastAvailablePage(): void {
    const data = this.pageData();
    const targetPage = data && data.totalPages > 0 ? data.totalPages - 1 : 0;
    this.goToPage(targetPage);
  }

  removeFilter(key: ActiveFilterPill['key']): void {
    switch (key) {
      case 'q':
        this.filterForm.controls.q.setValue('', { emitEvent: false });
        this.updateCriteria({ q: '', page: 0 }, false);
        break;
      case 'country':
        this.updateCriteria({ country: '', page: 0 }, true);
        break;
      case 'department':
        this.updateCriteria({ department: '', page: 0 }, true);
        break;
      case 'currency':
        this.onCurrencyChange('');
        break;
      case 'minSalary':
        this.filterForm.controls.minSalary.setValue('', { emitEvent: false });
        this.updateCriteria({ minSalary: '', page: 0 }, false);
        break;
      case 'maxSalary':
        this.filterForm.controls.maxSalary.setValue('', { emitEvent: false });
        this.updateCriteria({ maxSalary: '', page: 0 }, false);
        break;
    }
  }

  clearAllFilters(): void {
    const cleared = this.directoryState.clearAll();
    this.applyStateToControls(cleared);
    this.syncPublicQueryParams(cleared, false);
    this.triggerSearch(cleared);
  }

  retrySearch(): void {
    this.triggerSearch(this.state());
  }

  formatCount(count: number): string {
    return integerCountFormatter.format(count);
  }

  salaryControlError(controlName: 'minSalary' | 'maxSalary'): string | null {
    const control = this.filterForm.controls[controlName];
    if (control.disabled || !control.errors) {
      return null;
    }
    return (control.errors['decimalFormat'] ??
      control.errors['salaryRange'] ??
      'Enter a valid salary bound') as string;
  }

  salaryOrderError(): string | null {
    if (!this.hasCurrencySelected()) {
      return null;
    }
    return (this.filterForm.errors?.['salaryOrder'] as string | undefined) ?? null;
  }

  private setupSearchPipeline(): void {
    this.reloadTrigger$
      .pipe(
        switchMap((snapshot) => {
          this.loading.set(true);
          this.error.set(null);
          const params: EmployeeSearchParams = {
            q: snapshot.q,
            country: snapshot.country,
            department: snapshot.department,
            currency: snapshot.currency,
            minSalary: snapshot.minSalary,
            maxSalary: snapshot.maxSalary,
            page: snapshot.page,
            size: snapshot.size,
            sort: snapshot.sort,
            direction: snapshot.direction,
          };
          return this.api.searchEmployees(params).pipe(
            map((response) => ({ kind: 'success' as const, response })),
            catchError((err: unknown) =>
              of({ kind: 'error' as const, message: classifyHttpError(err).message }),
            ),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((outcome) => {
        this.loading.set(false);
        if (outcome.kind === 'success') {
          this.pageData.set(outcome.response);
          this.error.set(null);
        } else {
          this.error.set(outcome.message);
        }
      });
  }

  private setupFormStreams(): void {
    const search$ = this.filterForm.controls.q.valueChanges.pipe(
      debounceTime(300),
      distinctUntilChanged(),
      map((q) => ({ type: 'q' as const, q })),
    );

    const bounds$ = merge(
      this.filterForm.controls.minSalary.valueChanges,
      this.filterForm.controls.maxSalary.valueChanges,
    ).pipe(
      debounceTime(300),
      map(() => ({
        type: 'bounds' as const,
        minSalary: this.filterForm.controls.minSalary.value,
        maxSalary: this.filterForm.controls.maxSalary.value,
      })),
    );

    merge(search$, bounds$)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((change) => {
        if (this.syncingControls) {
          return;
        }
        if (change.type === 'q') {
          const next = this.directoryState.update({ q: change.q, page: 0 });
          this.triggerSearch(next);
          return;
        }

        if (!this.hasCurrencySelected() || !this.areSalaryBoundsValid()) {
          return;
        }
        const next = this.directoryState.update({
          minSalary: change.minSalary.trim(),
          maxSalary: change.maxSalary.trim(),
          page: 0,
        });
        this.triggerSearch(next);
      });
  }

  private areSalaryBoundsValid(): boolean {
    if (!this.hasCurrencySelected()) {
      return true;
    }
    const { minSalary, maxSalary } = this.filterForm.controls;
    return !minSalary.invalid && !maxSalary.invalid && !this.filterForm.hasError('salaryOrder');
  }

  private updateCriteria(partial: Partial<DirectoryStateSnapshot>, syncUrl: boolean): void {
    const next = this.directoryState.update(partial);
    this.applyStateToControls(next);
    if (syncUrl) {
      this.syncPublicQueryParams(next, false);
    }
    this.triggerSearch(next);
  }

  private triggerSearch(snapshot: DirectoryStateSnapshot): void {
    if (snapshot.currency && !this.areSalaryBoundsValid()) {
      return;
    }
    this.reloadTrigger$.next(snapshot);
  }

  private syncPublicQueryParams(snapshot: DirectoryStateSnapshot, replaceUrl: boolean): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: this.directoryState.toPublicQueryParams(snapshot),
      replaceUrl,
    });
  }

  private applyStateToControls(snapshot: DirectoryStateSnapshot): void {
    this.syncingControls = true;
    try {
      const hasCurrency = snapshot.currency.length > 0;
      const minControl = this.filterForm.controls.minSalary;
      const maxControl = this.filterForm.controls.maxSalary;

      if (hasCurrency) {
        minControl.enable({ emitEvent: false });
        maxControl.enable({ emitEvent: false });
      } else {
        minControl.disable({ emitEvent: false });
        maxControl.disable({ emitEvent: false });
      }

      this.filterForm.patchValue(
        {
          q: snapshot.q,
          country: snapshot.country,
          department: snapshot.department,
          currency: snapshot.currency,
          minSalary: hasCurrency ? snapshot.minSalary : '',
          maxSalary: hasCurrency ? snapshot.maxSalary : '',
        },
        { emitEvent: false },
      );
      this.filterForm.updateValueAndValidity({ emitEvent: false });
    } finally {
      this.syncingControls = false;
    }
  }
}
