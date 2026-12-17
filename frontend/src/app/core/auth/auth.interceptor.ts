import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

import { API_BASE_URL, buildApiUrl } from '../config/api.config';
import { AuthStore } from './auth.store';

export function isSameOriginProtectedApiRequest(
  requestUrl: string,
  apiBaseUrl: string,
  pageOrigin: string,
): boolean {
  if (!requestUrl || requestUrl.startsWith('//')) {
    return false;
  }
  const normalizedBase = apiBaseUrl.endsWith('/') ? apiBaseUrl.slice(0, -1) : apiBaseUrl;
  const loginPath = buildApiUrl(normalizedBase, '/auth/login');

  let pathname: string;
  if (requestUrl.startsWith('/')) {
    const queryIndex = requestUrl.indexOf('?');
    pathname = queryIndex >= 0 ? requestUrl.slice(0, queryIndex) : requestUrl;
  } else {
    try {
      const parsed = new URL(requestUrl);
      if (parsed.origin !== pageOrigin) {
        return false;
      }
      pathname = parsed.pathname;
    } catch {
      return false;
    }
  }

  if (pathname === loginPath) {
    return false;
  }
  return pathname === normalizedBase || pathname.startsWith(`${normalizedBase}/`);
}

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authStore = inject(AuthStore);
  const router = inject(Router);
  const apiBaseUrl = inject(API_BASE_URL);
  const origin = typeof window !== 'undefined' ? window.location.origin : 'http://localhost';

  if (!isSameOriginProtectedApiRequest(req.url, apiBaseUrl, origin)) {
    return next(req);
  }

  const requestEpoch = authStore.sessionEpoch();
  const token = authStore.accessToken();
  const authorizedReq =
    token && !req.headers.has('Authorization')
      ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
      : req;

  return next(authorizedReq).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse) {
        if (error.status === 401) {
          authStore.handleUnauthorizedForEpoch(requestEpoch);
        } else if (error.status === 403 && requestEpoch === authStore.sessionEpoch()) {
          void router.navigateByUrl('/access-denied');
        }
      }
      return throwError(() => error);
    }),
  );
};
