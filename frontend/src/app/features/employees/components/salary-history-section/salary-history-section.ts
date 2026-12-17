import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { catchError, map, of, Subject, switchMap } from 'rxjs';

import { classifyHttpError } from '../../../../core/http/http-error.util';
import { PageResponse } from '../../../../core/http/pagination.model';
import { formatUtcTimestamp } from '../../../../shared/date/utc-format';
import {
  formatSignedMoneyDelta,
  formatSignedPercentage,
} from '../../../../shared/money/decimal-money';
import { DecimalMoneyPipe } from '../../../../shared/pipes/decimal-money.pipe';
import { SalaryChange, SalaryChangeType } from '../../models/employee.models';
import { EmployeeApiService } from '../../services/employee-api.service';

interface HistoryFetchRequest {
  readonly employeeId: string;
  readonly page: number;
  readonly size: number;
}

const integerFormatter = new Intl.NumberFormat('en-US');

@Component({
  selector: 'app-salary-history-section',
  imports: [MatButtonModule, DecimalMoneyPipe],
  templateUrl: './salary-history-section.html',
  styleUrl: './salary-history-section.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SalaryHistorySection {
  private readonly api = inject(EmployeeApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly employeeId = input.required<string>();
  readonly refreshCounter = input(0);

  readonly page = signal(0);
  readonly size = signal(25);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly pageData = signal<PageResponse<SalaryChange> | null>(null);

  readonly pageSizeOptions = [10, 25, 50] as const;

  readonly countLabel = computed(() => {
    const data = this.pageData();
    if (!data) {
      return '';
    }
    return `${integerFormatter.format(data.totalElements)} ${data.totalElements === 1 ? 'entry' : 'entries'}`;
  });

  private readonly fetchTrigger$ = new Subject<HistoryFetchRequest>();
  private lastEmployeeId = '';
  private lastRefreshCounter = -1;

  constructor() {
    this.fetchTrigger$
      .pipe(
        switchMap((req) => {
          this.loading.set(true);
          this.error.set(null);
          return this.api.getSalaryHistory(req.employeeId, req.page, req.size).pipe(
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

    effect(() => {
      const id = this.employeeId();
      const refresh = this.refreshCounter();
      if (!id) {
        return;
      }
      const employeeChanged = id !== this.lastEmployeeId;
      const refreshChanged = refresh !== this.lastRefreshCounter;

      if (employeeChanged || refreshChanged) {
        this.lastEmployeeId = id;
        this.lastRefreshCounter = refresh;
        if (employeeChanged || refresh > 0) {
          this.page.set(0);
          if (employeeChanged) {
            this.pageData.set(null);
          }
        }
        this.triggerLoad();
      }
    });
  }

  retry(): void {
    this.triggerLoad();
  }

  goToPage(targetPage: number): void {
    if (targetPage < 0) {
      return;
    }
    this.page.set(targetPage);
    this.triggerLoad();
  }

  onSizeChange(newSize: number): void {
    this.size.set(newSize);
    this.page.set(0);
    this.triggerLoad();
  }

  changeTypeLabel(changeType: SalaryChangeType): string {
    switch (changeType) {
      case 'INITIAL':
        return 'Starting salary';
      case 'INCREASE':
        return 'Increase';
      case 'DECREASE':
        return 'Decrease';
    }
  }

  formatDelta(item: SalaryChange): string {
    return formatSignedMoneyDelta(item.changeAmount, item.currency, item.changeType, '—');
  }

  formatPct(item: SalaryChange): string {
    return formatSignedPercentage(item.changePercentage, item.changeType, '—');
  }

  formatUtc(iso: string): string {
    return formatUtcTimestamp(iso);
  }

  formatCount(count: number): string {
    return integerFormatter.format(count);
  }

  private triggerLoad(): void {
    this.fetchTrigger$.next({
      employeeId: this.employeeId(),
      page: this.page(),
      size: this.size(),
    });
  }
}
