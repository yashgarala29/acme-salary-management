export type KnownApiErrorCode =
  | 'VALIDATION'
  | 'UNAUTHENTICATED'
  | 'FORBIDDEN'
  | 'EMPLOYEE_NOT_FOUND'
  | 'DUPLICATE_EMPLOYEE_CODE'
  | 'STALE_VERSION'
  | 'TOO_MANY_REQUESTS'
  | 'REQUEST_ERROR'
  | 'INTERNAL_ERROR'
  | 'SERVICE_UNAVAILABLE';

export type ApiErrorCode = KnownApiErrorCode | (string & {});

export type FieldErrors = Readonly<Record<string, string>>;

/**
 * Typed mirror of the backend {@code ApiError} response envelope.
 */
export interface ApiError {
  readonly code: ApiErrorCode;
  readonly message: string;
  readonly fieldErrors: FieldErrors;
}

export function isApiError(value: unknown): value is ApiError {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  if (
    typeof candidate['code'] !== 'string' ||
    typeof candidate['message'] !== 'string' ||
    typeof candidate['fieldErrors'] !== 'object' ||
    candidate['fieldErrors'] === null
  ) {
    return false;
  }
  return Object.values(candidate['fieldErrors'] as Record<string, unknown>).every(
    (entry) => typeof entry === 'string',
  );
}
