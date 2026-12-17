import { HttpClient } from '@angular/common/http';
import { computed, effect, inject, Injectable, signal } from '@angular/core';
import { catchError, finalize, Observable, of, shareReplay, tap, throwError } from 'rxjs';

import { CatalogsResponse } from '../../features/employees/models/employee.models';
import { AuthStore } from '../auth/auth.store';
import { API_BASE_URL, buildApiUrl } from '../config/api.config';
import { classifyHttpError } from '../http/http-error.util';

/**
 * Session-scoped cache for authoritative reference catalogs from GET /api/v1/catalogs.
 */
@Injectable({ providedIn: 'root' })
export class CatalogStore {
  private readonly http = inject(HttpClient);
  private readonly authStore = inject(AuthStore);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  private readonly catalogsSignal = signal<CatalogsResponse | null>(null);
  private readonly loadingSignal = signal(false);
  private readonly errorSignal = signal<string | null>(null);

  private loadedEpoch = -1;
  private inflightRequest$: Observable<CatalogsResponse> | null = null;
  private inflightEpoch = -1;

  readonly catalogs = this.catalogsSignal.asReadonly();
  readonly countries = computed(() => this.catalogsSignal()?.countries ?? []);
  readonly currencies = computed(() => this.catalogsSignal()?.currencies ?? []);
  readonly departments = computed(() => this.catalogsSignal()?.departments ?? []);
  readonly loading = this.loadingSignal.asReadonly();
  readonly error = this.errorSignal.asReadonly();

  constructor() {
    effect(() => {
      const currentEpoch = this.authStore.sessionEpoch();
      if (!this.authStore.isAuthenticated() || this.loadedEpoch !== currentEpoch) {
        this.clear();
      }
    });
  }

  ensureLoaded(): Observable<CatalogsResponse | null> {
    if (!this.authStore.isAuthenticated()) {
      return of(null);
    }
    const epoch = this.authStore.sessionEpoch();
    if (this.loadedEpoch === epoch && this.catalogsSignal() !== null) {
      return of(this.catalogsSignal());
    }
    if (this.inflightRequest$ && this.inflightEpoch === epoch) {
      return this.inflightRequest$;
    }

    this.loadingSignal.set(true);
    this.errorSignal.set(null);
    this.inflightEpoch = epoch;

    const request$ = this.http
      .get<CatalogsResponse>(buildApiUrl(this.apiBaseUrl, '/catalogs'))
      .pipe(
        tap((response) => {
          if (this.authStore.sessionEpoch() !== epoch) {
            return;
          }
          this.loadedEpoch = epoch;
          this.catalogsSignal.set(response);
        }),
        catchError((error: unknown) => {
          if (this.authStore.sessionEpoch() === epoch) {
            const classified = classifyHttpError(error);
            this.errorSignal.set(classified.message);
          }
          return throwError(() => error);
        }),
        finalize(() => {
          if (this.inflightEpoch === epoch) {
            this.inflightRequest$ = null;
            this.loadingSignal.set(false);
          }
        }),
        shareReplay(1),
      );

    this.inflightRequest$ = request$;
    return request$;
  }

  retry(): void {
    this.loadedEpoch = -1;
    this.inflightRequest$ = null;
    this.ensureLoaded().subscribe({ error: () => void 0 });
  }

  countryLabel(code: string): string {
    return this.countries().find((item) => item.code === code)?.label ?? code;
  }

  departmentLabel(code: string): string {
    return this.departments().find((item) => item.code === code)?.label ?? code;
  }

  currencyLabel(code: string): string {
    return this.currencies().find((item) => item.code === code)?.label ?? code;
  }

  clear(): void {
    this.loadedEpoch = -1;
    this.inflightEpoch = -1;
    this.inflightRequest$ = null;
    this.catalogsSignal.set(null);
    this.loadingSignal.set(false);
    this.errorSignal.set(null);
  }
}
