import { HttpClient, HttpHeaders } from '@angular/common/http';
import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, finalize, map, Observable, of, switchMap, throwError } from 'rxjs';

import {
  LoginRequest,
  LoginResponse,
  SessionResponse,
} from '../../features/auth/models/auth.models';
import { API_BASE_URL, buildApiUrl } from '../config/api.config';
import { classifyHttpError } from '../http/http-error.util';

export interface AuthSession {
  readonly accessToken: string;
  readonly actor: string;
  readonly expiresAtMs: number;
}

/**
 * Validates that post-login redirects stay inside application routes and avoid protocol-relative URLs.
 */
export function sanitizeReturnUrl(rawUrl: string | null | undefined): string {
  if (!rawUrl || !rawUrl.startsWith('/') || rawUrl.startsWith('//')) {
    return '/employees';
  }
  if (rawUrl === '/' || rawUrl === '/login' || rawUrl.startsWith('/login?')) {
    return '/employees';
  }
  return rawUrl;
}

/**
 * Ephemeral in-memory authentication store. Tokens are intentionally never persisted across reloads.
 */
@Injectable({ providedIn: 'root' })
export class AuthStore {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  private readonly sessionSignal = signal<AuthSession | null>(null);
  private readonly noticeSignal = signal<string | null>(null);
  private readonly epochSignal = signal(0);
  private readonly loggingOutSignal = signal(false);

  private expiryTimerId: ReturnType<typeof setTimeout> | null = null;

  readonly session = this.sessionSignal.asReadonly();
  readonly actor = computed(() => this.sessionSignal()?.actor ?? null);
  readonly isAuthenticated = computed(() => this.sessionSignal() !== null);
  readonly accessToken = computed(() => this.sessionSignal()?.accessToken ?? null);
  readonly notice = this.noticeSignal.asReadonly();
  readonly sessionEpoch = this.epochSignal.asReadonly();
  readonly loggingOut = this.loggingOutSignal.asReadonly();

  constructor() {
    this.destroyRef.onDestroy(() => this.clearExpiryTimer());
  }

  login(credentials: LoginRequest): Observable<AuthSession> {
    const attemptEpoch = this.epochSignal();
    this.noticeSignal.set(null);

    return this.http
      .post<LoginResponse>(buildApiUrl(this.apiBaseUrl, '/auth/login'), credentials)
      .pipe(
        switchMap((tokenResponse) => {
          const headers = new HttpHeaders({
            Authorization: `${tokenResponse.tokenType} ${tokenResponse.accessToken}`,
          });
          return this.http
            .get<SessionResponse>(buildApiUrl(this.apiBaseUrl, '/session'), { headers })
            .pipe(
              map((sessionView) => ({
                accessToken: tokenResponse.accessToken,
                actor: sessionView.actor,
                expiresAtMs: Date.now() + Math.max(1, tokenResponse.expiresIn) * 1000,
              })),
            );
        }),
        map((established) => {
          if (this.epochSignal() !== attemptEpoch) {
            throw new Error('Authentication attempt superseded by newer session event');
          }
          this.setAuthenticatedSession(established);
          return established;
        }),
      );
  }

  logout(): void {
    const active = this.sessionSignal();
    const token = active?.accessToken;
    this.clearSessionState(null);

    if (!token) {
      void this.router.navigateByUrl('/login');
      return;
    }

    this.loggingOutSignal.set(true);
    const headers = new HttpHeaders({
      Authorization: `Bearer ${token}`,
    });

    this.http
      .post<void>(buildApiUrl(this.apiBaseUrl, '/auth/logout'), null, { headers })
      .pipe(
        catchError((error: unknown) => {
          const classified = classifyHttpError(error);
          if (classified.status !== 401) {
            this.noticeSignal.set(
              'Signed out locally, but server token revocation could not be confirmed.',
            );
          }
          return of(void 0);
        }),
        finalize(() => {
          this.loggingOutSignal.set(false);
        }),
      )
      .subscribe(() => {
        void this.router.navigateByUrl('/login');
      });
  }

  handleUnauthorizedForEpoch(requestEpoch: number, returnUrl?: string): void {
    if (requestEpoch !== this.epochSignal() || this.sessionSignal() === null) {
      return;
    }
    this.clearSessionState('Your session expired or was signed out. Please sign in again.');
    const targetReturn = sanitizeReturnUrl(returnUrl ?? this.router.url);
    void this.router.navigate(['/login'], {
      queryParams: targetReturn !== '/employees' ? { returnUrl: targetReturn } : undefined,
    });
  }

  clearNotice(): void {
    this.noticeSignal.set(null);
  }

  setNotice(message: string): void {
    this.noticeSignal.set(message);
  }

  private setAuthenticatedSession(session: AuthSession): void {
    this.clearExpiryTimer();
    this.epochSignal.update((epoch) => epoch + 1);
    const sessionEpoch = this.epochSignal();
    this.sessionSignal.set(session);

    const remainingMs = Math.max(1000, session.expiresAtMs - Date.now());
    this.expiryTimerId = setTimeout(() => {
      this.handleUnauthorizedForEpoch(sessionEpoch);
    }, remainingMs);
  }

  private clearSessionState(notice: string | null): void {
    this.clearExpiryTimer();
    this.epochSignal.update((epoch) => epoch + 1);
    this.sessionSignal.set(null);
    this.noticeSignal.set(notice);
  }

  private clearExpiryTimer(): void {
    if (this.expiryTimerId !== null) {
      clearTimeout(this.expiryTimerId);
      this.expiryTimerId = null;
    }
  }
}

export function rethrowIfError(error: unknown): Observable<never> {
  return throwError(() => error);
}
