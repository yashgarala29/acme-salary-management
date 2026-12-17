import { isApiError } from './api-error.model';

describe('ApiError model guard', () => {
  it('accepts valid backend ApiError payloads', () => {
    expect(
      isApiError({
        code: 'VALIDATION',
        message: 'Invalid salary revision',
        fieldErrors: { annualAmount: 'Amount must differ from current salary' },
      }),
    ).toBe(true);

    expect(
      isApiError({
        code: 'TOO_MANY_REQUESTS',
        message: 'Too many login attempts. Please try again later.',
        fieldErrors: {},
      }),
    ).toBe(true);
  });

  it('rejects malformed or partial error payloads', () => {
    expect(isApiError(null)).toBe(false);
    expect(isApiError('error')).toBe(false);
    expect(isApiError({ code: 'VALIDATION', message: 'missing fieldErrors' })).toBe(false);
    expect(
      isApiError({
        code: 'VALIDATION',
        message: 'bad fieldErrors entry',
        fieldErrors: { username: 42 },
      }),
    ).toBe(false);
  });
});
