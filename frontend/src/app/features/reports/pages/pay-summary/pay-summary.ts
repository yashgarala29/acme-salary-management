import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  OnInit,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { Router, RouterLink } from '@angular/router';
import { catchError, map, of, Subject, switchMap } from 'rxjs';

import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';
import { DecimalMoneyPipe } from '../../../../shared/pipes/decimal-money.pipe';
import { DirectoryStateService } from '../../../employees/services/directory-state.service';
import {
  PaySummaryGroup,
  PaySummaryQuery,
  PaySummaryResponse,
} from '../../models/pay-summary.models';
import { ReportApiService } from '../../services/report-api.service';

const integerFormatter = new Intl.NumberFormat('en-US');

@Component({
  selector: 'app-pay-summary-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatFormFieldModule,
    MatSelectModule,
    MatButtonModule,
    DecimalMoneyPipe,
  ],
  templateUrl: './pay-summary.html',
  styleUrl: './pay-summary.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PaySummaryPage implements OnInit {
  private readonly api = inject(ReportApiService);
  readonly catalogStore = inject(CatalogStore);
  private readonly directoryState = inject(DirectoryStateService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly fetchTrigger$ = new Subject<PaySummaryQuery>();

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly summary = signal<PaySummaryResponse | null>(null);
  readonly appliedScope = signal<PaySummaryQuery>({ country: '', department: '', currency: '' });

  readonly filterForm = new FormGroup({
    country: new FormControl('', { nonNullable: true }),
    department: new FormControl('', { nonNullable: true }),
    currency: new FormControl('', { nonNullable: true }),
  });

  readonly hasActiveFilters = computed(() => {
    const scope = this.appliedScope();
    return Boolean(scope.country || scope.department || scope.currency);
  });

  readonly totalHeadcount = computed(() => {
    const groups = this.summary()?.groups ?? [];
    return groups.reduce((acc, group) => acc + group.employeeCount, 0);
  });

  readonly representedCurrenciesCount = computed(() => this.summary()?.groups.length ?? 0);

  headcountSharePercent(count: number): number {
    const total = this.totalHeadcount();
    if (total <= 0) {
      return 0;
    }
    return Math.round((count / total) * 100);
  }

  readonly scopeSummaryText = computed(() => {
    const scope = this.appliedScope();
    const countryPart = scope.country
      ? this.catalogStore.countryLabel(scope.country)
      : 'All countries';
    const departmentPart = scope.department
      ? this.catalogStore.departmentLabel(scope.department)
      : 'All departments';
    const currencyPart = scope.currency ? scope.currency : 'All currencies';
    return `${countryPart} · ${departmentPart} · ${currencyPart}`;
  });

  constructor() {
    this.fetchTrigger$
      .pipe(
        switchMap((query) => {
          this.loading.set(true);
          this.error.set(null);
          return this.api.getPaySummary(query).pipe(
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
          this.summary.set(outcome.response);
          this.error.set(null);
        } else {
          this.error.set(outcome.message);
        }
      });
  }

  ngOnInit(): void {
    this.loadReport();
  }

  onFilterChange(): void {
    this.loadReport();
  }

  clearFilters(): void {
    this.filterForm.reset({ country: '', department: '', currency: '' });
    this.loadReport();
  }

  retry(): void {
    this.loadReport();
  }

  viewEmployeesForGroup(group: PaySummaryGroup): void {
    const scope = this.appliedScope();
    const next = this.directoryState.applyReportScope({
      country: scope.country ?? '',
      department: scope.department ?? '',
      currency: group.currency,
    });
    void this.router.navigate(['/employees'], {
      queryParams: this.directoryState.toPublicQueryParams(next),
    });
  }

  formatCount(count: number): string {
    return integerFormatter.format(count);
  }

  private loadReport(): void {
    const raw = this.filterForm.getRawValue();
    const query: PaySummaryQuery = {
      country: raw.country.trim(),
      department: raw.department.trim(),
      currency: raw.currency.trim(),
    };
    this.appliedScope.set(query);
    this.fetchTrigger$.next(query);
  }
}
