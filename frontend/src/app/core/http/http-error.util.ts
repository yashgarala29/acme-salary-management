import { HttpErrorResponse } from '@angular/common/http';

import { ApiErrorCode, FieldErrors, isApiError } from './api-error.model';

export type HttpErrorKind =
  | 'validation'
  | 'unauthenticated'
  | 'forbidden'
  | 'not_found'
  | 'conflict'
  | 'throttled'
  | 'unavailable'
  | 'server'
  | 'network';

export interface ClassifiedHttpError {
  readonly kind: HttpErrorKind;
  readonly status: number;
  readonly code: ApiErrorCode | 'NETWORK_ERROR';
  readonly message: string;
  readonly fieldErrors: FieldErrors;
  readonly retryAfterSeconds: number | null;
}

const DEFAULT_THROTTLE_SECONDS = 60;
const MAX_THROTTLE_SECONDS = 3600;

export function parseRetryAfterSeconds(headerValue: string | null): number {
  if (!headerValue || !headerValue.trim()) {
    return DEFAULT_THROTTLE_SECONDS;
  }
  const trimmed = headerValue.trim();
  if (/^[0-9]+$/.test(trimmed)) {
    const parsed = Number.parseInt(trimmed, 10);
    if (parsed >= 1) {
      return Math.min(parsed, MAX_THROTTLE_SECONDS);
    }
    return 1;
  }
  const targetMs = Date.parse(trimmed);
  if (!Number.isNaN(targetMs)) {
    const diffSeconds = Math.ceil((targetMs - Date.now()) / 1000);
    if (diffSeconds >= 1) {
      return Math.min(diffSeconds, MAX_THROTTLE_SECONDS);
    }
  }
  return DEFAULT_THROTTLE_SECONDS;
}

export function classifyHttpError(error: unknown): ClassifiedHttpError {
  if (!(error instanceof HttpErrorResponse)) {
    return {
      kind: 'server',
      status: 500,
      code: 'INTERNAL_ERROR',
      message: 'An unexpected error occurred. Please try again.',
      fieldErrors: {},
      retryAfterSeconds: null,
    };
  }

  if (error.status === 0) {
    return {
      kind: 'network',
      status: 0,
      code: 'NETWORK_ERROR',
      message: 'Unable to reach the server. Check your connection and try again.',
      fieldErrors: {},
      retryAfterSeconds: null,
    };
  }

  const payload = isApiError(error.error) ? error.error : null;
  const fieldErrors = payload?.fieldErrors ?? {};

  switch (error.status) {
    case 400:
      return {
        kind: 'validation',
        status: 400,
        code: payload?.code ?? 'VALIDATION',
        message: payload?.message ?? 'Check the highlighted fields and try again.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    case 401:
      return {
        kind: 'unauthenticated',
        status: 401,
        code: payload?.code ?? 'UNAUTHENTICATED',
        message: payload?.message ?? 'Authentication is required.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    case 403:
      return {
        kind: 'forbidden',
        status: 403,
        code: payload?.code ?? 'FORBIDDEN',
        message: payload?.message ?? 'You do not have permission to perform this action.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    case 404:
      return {
        kind: 'not_found',
        status: 404,
        code: payload?.code ?? 'EMPLOYEE_NOT_FOUND',
        message: payload?.message ?? 'The requested record was not found.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    case 409:
      return {
        kind: 'conflict',
        status: 409,
        code: payload?.code ?? 'STALE_VERSION',
        message: payload?.message ?? 'The record changed since you loaded it.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    case 429: {
      const retryAfterSeconds = parseRetryAfterSeconds(error.headers.get('Retry-After'));
      return {
        kind: 'throttled',
        status: 429,
        code: payload?.code ?? 'TOO_MANY_REQUESTS',
        message: payload?.message ?? 'Too many login attempts. Please try again later.',
        fieldErrors,
        retryAfterSeconds,
      };
    }
    case 503:
      return {
        kind: 'unavailable',
        status: 503,
        code: payload?.code ?? 'SERVICE_UNAVAILABLE',
        message:
          payload?.message ?? 'The service is temporarily unavailable. Please try again shortly.',
        fieldErrors,
        retryAfterSeconds: null,
      };
    default:
      return {
        kind: 'server',
        status: error.status,
        code: payload?.code ?? 'INTERNAL_ERROR',
        message: payload?.message ?? 'An unexpected server error occurred. Please try again.',
        fieldErrors,
        retryAfterSeconds: null,
      };
  }
}
