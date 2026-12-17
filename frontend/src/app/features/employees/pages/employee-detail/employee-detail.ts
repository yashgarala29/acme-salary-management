import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  OnInit,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { catchError, map, of, Subject, switchMap } from 'rxjs';

import { CatalogStore } from '../../../../core/catalog/catalog.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';
import { HasUnsavedChanges } from '../../../../core/navigation/unsaved-changes.guard';
import { formatUtcTimestamp } from '../../../../shared/date/utc-format';
import { formatMoney } from '../../../../shared/money/decimal-money';
import { DecimalMoneyPipe } from '../../../../shared/pipes/decimal-money.pipe';
import { SalaryHistorySection } from '../../components/salary-history-section/salary-history-section';
import { SalaryRevisionPanel } from '../../components/salary-revision-panel/salary-revision-panel';
import { Employee } from '../../models/employee.models';
import { DirectoryStateService } from '../../services/directory-state.service';
import { EmployeeApiService } from '../../services/employee-api.service';

@Component({
  selector: 'app-employee-detail-page',
  imports: [
    RouterLink,
    MatButtonModule,
    DecimalMoneyPipe,
    SalaryRevisionPanel,
    SalaryHistorySection,
  ],
  templateUrl: './employee-detail.html',
  styleUrl: './employee-detail.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmployeeDetailPage implements OnInit, HasUnsavedChanges {
  private readonly api = inject(EmployeeApiService);
  readonly catalogStore = inject(CatalogStore);
  readonly directoryState = inject(DirectoryStateService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  private readonly revisionPanel = viewChild(SalaryRevisionPanel);
  private readonly loadId$ = new Subject<string>();

  readonly employee = signal<Employee | null>(null);
  readonly loading = signal(true);
  readonly error = signal<{ status: number; message: string } | null>(null);
  readonly successBanner = signal<string | null>(null);
  readonly historyRefreshCounter = signal(0);

  private currentEmployeeId = '';

  constructor() {
    this.loadId$
      .pipe(
        switchMap((id) => {
          this.loading.set(true);
          this.error.set(null);
          return this.api.getEmployee(id).pipe(
            map((emp) => ({ kind: 'success' as const, employee: emp })),
            catchError((err: unknown) => {
              const classified = classifyHttpError(err);
              return of({
                kind: 'error' as const,
                status: classified.status,
                message: classified.message,
              });
            }),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((outcome) => {
        this.loading.set(false);
        if (outcome.kind === 'success') {
          this.employee.set(outcome.employee);
          this.error.set(null);
        } else {
          this.employee.set(null);
          this.error.set({ status: outcome.status, message: outcome.message });
        }
      });
  }

  ngOnInit(): void {
    const navBanner = (history.state as { banner?: unknown } | null)?.banner;
    if (typeof navBanner === 'string' && navBanner.trim()) {
      this.successBanner.set(navBanner);
    }

    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('id') ?? '';
      this.currentEmployeeId = id;
      if (!id.trim()) {
        this.loading.set(false);
        this.employee.set(null);
        this.error.set({ status: 400, message: 'Employee identifier is missing.' });
        return;
      }
      this.loadId$.next(id);
    });
  }

  hasUnsavedChanges(): boolean {
    return this.revisionPanel()?.hasUnsavedChanges() ?? false;
  }

  retryLoad(): void {
    if (this.currentEmployeeId) {
      this.loadId$.next(this.currentEmployeeId);
    }
  }

  onEmployeeUpdated(updated: Employee): void {
    this.employee.set(updated);
  }

  onRevisionSaved(updated: Employee): void {
    this.employee.set(updated);
    this.directoryState.markDirty();
    this.successBanner.set(
      `Salary updated to ${formatMoney(updated.annualAmount, updated.currency)} (v${updated.version}).`,
    );
    this.historyRefreshCounter.update((count) => count + 1);
  }

  onHistoryRefreshRequested(): void {
    this.historyRefreshCounter.update((count) => count + 1);
  }

  formatUtc(iso: string): string {
    return formatUtcTimestamp(iso);
  }
}
