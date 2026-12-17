import { effect, inject, Injectable, signal } from '@angular/core';
import { ParamMap } from '@angular/router';

import { AuthStore } from '../../../core/auth/auth.store';
import { EmployeeSortField, SortDirection } from '../models/employee.models';

export interface DirectoryStateSnapshot {
  readonly q: string;
  readonly country: string;
  readonly department: string;
  readonly currency: string;
  readonly minSalary: string;
  readonly maxSalary: string;
  readonly page: number;
  readonly size: number;
  readonly sort: EmployeeSortField;
  readonly direction: SortDirection;
}

const ALLOWED_SORTS: ReadonlySet<EmployeeSortField> = new Set([
  'employeeCode',
  'displayName',
  'country',
  'department',
  'annualAmount',
  'createdAt',
  'updatedAt',
]);

const ALLOWED_PAGE_SIZES: ReadonlySet<number> = new Set([10, 25, 50, 100]);

export const DEFAULT_DIRECTORY_STATE: DirectoryStateSnapshot = {
  q: '',
  country: '',
  department: '',
  currency: '',
  minSalary: '',
  maxSalary: '',
  page: 0,
  size: 25,
  sort: 'employeeCode',
  direction: 'ASC',
};

/**
 * Session-scoped directory filter state. Sensitive search text and salary bounds stay strictly in
 * memory; non-sensitive filter selections can hydrate from validated URL query parameters.
 */
@Injectable({ providedIn: 'root' })
export class DirectoryStateService {
  private readonly authStore = inject(AuthStore);

  private readonly stateSignal = signal<DirectoryStateSnapshot>(DEFAULT_DIRECTORY_STATE);
  private readonly revisionCounterSignal = signal(0);
  private lastKnownEpoch = -1;

  readonly state = this.stateSignal.asReadonly();
  readonly refreshVersion = this.revisionCounterSignal.asReadonly();

  constructor() {
    effect(() => {
      const currentEpoch = this.authStore.sessionEpoch();
      if (!this.authStore.isAuthenticated() || this.lastKnownEpoch !== currentEpoch) {
        this.lastKnownEpoch = currentEpoch;
        this.stateSignal.set(DEFAULT_DIRECTORY_STATE);
        this.revisionCounterSignal.set(0);
      }
    });
  }

  update(partial: Partial<DirectoryStateSnapshot>): DirectoryStateSnapshot {
    const merged: DirectoryStateSnapshot = {
      ...this.stateSignal(),
      ...partial,
    };
    const normalized = this.normalize(merged);
    this.stateSignal.set(normalized);
    return normalized;
  }

  clearAll(): DirectoryStateSnapshot {
    this.stateSignal.set(DEFAULT_DIRECTORY_STATE);
    return DEFAULT_DIRECTORY_STATE;
  }

  /**
   * Applies report currency/country/department scope while clearing unrelated previous search text
   * and salary bounds.
   */
  applyReportScope(scope: {
    country?: string;
    department?: string;
    currency?: string;
  }): DirectoryStateSnapshot {
    const next: DirectoryStateSnapshot = this.normalize({
      ...DEFAULT_DIRECTORY_STATE,
      country: scope.country ?? '',
      department: scope.department ?? '',
      currency: scope.currency ?? '',
    });
    this.stateSignal.set(next);
    this.markDirty();
    return next;
  }

  /**
   * Pre-fills search text cleanly (used for duplicate registration lookup recovery).
   */
  lookupEmployeeCode(employeeCode: string): DirectoryStateSnapshot {
    const next = this.normalize({
      ...DEFAULT_DIRECTORY_STATE,
      q: employeeCode.trim().toUpperCase(),
    });
    this.stateSignal.set(next);
    this.markDirty();
    return next;
  }

  /**
   * Applies validated non-sensitive query params while retaining in-memory q/minSalary/maxSalary.
   */
  syncFromQueryParams(queryParams: ParamMap): DirectoryStateSnapshot {
    if (queryParams.keys.length === 0) {
      return this.stateSignal();
    }

    const current = this.stateSignal();
    const country = normalizeCode(queryParams.get('country'));
    const department = normalizeCode(queryParams.get('department'));
    const currency = normalizeCode(queryParams.get('currency'));
    const page = parseNonNegativeInt(queryParams.get('page'), current.page);
    const size = parsePageSize(queryParams.get('size'), current.size);
    const sort = parseSort(queryParams.get('sort'), current.sort);
    const direction = parseDirection(queryParams.get('direction'), current.direction);

    const next = this.normalize({
      ...current,
      country,
      department,
      currency,
      page,
      size,
      sort,
      direction,
    });
    this.stateSignal.set(next);
    return next;
  }

  toPublicQueryParams(
    snapshot: DirectoryStateSnapshot = this.stateSignal(),
  ): Record<string, string> {
    const params: Record<string, string> = {};
    if (snapshot.country) {
      params['country'] = snapshot.country;
    }
    if (snapshot.department) {
      params['department'] = snapshot.department;
    }
    if (snapshot.currency) {
      params['currency'] = snapshot.currency;
    }
    if (snapshot.page > 0) {
      params['page'] = String(snapshot.page);
    }
    if (snapshot.size !== 25) {
      params['size'] = String(snapshot.size);
    }
    if (snapshot.sort !== 'employeeCode') {
      params['sort'] = snapshot.sort;
    }
    if (snapshot.direction !== 'ASC') {
      params['direction'] = snapshot.direction;
    }
    return params;
  }

  markDirty(): void {
    this.revisionCounterSignal.update((value) => value + 1);
  }

  private normalize(candidate: DirectoryStateSnapshot): DirectoryStateSnapshot {
    const currency = candidate.currency.trim();
    const hasCurrency = currency.length > 0;
    const sort =
      candidate.sort === 'annualAmount' && !hasCurrency ? 'employeeCode' : candidate.sort;
    return {
      q: candidate.q.slice(0, 100),
      country: candidate.country.trim(),
      department: candidate.department.trim(),
      currency,
      minSalary: hasCurrency ? candidate.minSalary : '',
      maxSalary: hasCurrency ? candidate.maxSalary : '',
      page: Number.isInteger(candidate.page) && candidate.page >= 0 ? candidate.page : 0,
      size: ALLOWED_PAGE_SIZES.has(candidate.size) ? candidate.size : 25,
      sort: ALLOWED_SORTS.has(sort) ? sort : 'employeeCode',
      direction: candidate.direction === 'DESC' ? 'DESC' : 'ASC',
    };
  }
}

function normalizeCode(raw: string | null): string {
  return raw ? raw.trim() : '';
}

function parseNonNegativeInt(raw: string | null, fallback: number): number {
  if (raw === null || !/^[0-9]+$/.test(raw.trim())) {
    return fallback;
  }
  const value = Number.parseInt(raw.trim(), 10);
  return Number.isSafeInteger(value) && value >= 0 ? value : fallback;
}

function parsePageSize(raw: string | null, fallback: number): number {
  if (raw === null || !/^[0-9]+$/.test(raw.trim())) {
    return fallback;
  }
  const value = Number.parseInt(raw.trim(), 10);
  return ALLOWED_PAGE_SIZES.has(value) ? value : fallback;
}

function parseSort(raw: string | null, fallback: EmployeeSortField): EmployeeSortField {
  if (raw && ALLOWED_SORTS.has(raw as EmployeeSortField)) {
    return raw as EmployeeSortField;
  }
  return fallback;
}

function parseDirection(raw: string | null, fallback: SortDirection): SortDirection {
  if (raw === 'ASC' || raw === 'DESC') {
    return raw;
  }
  return fallback;
}
