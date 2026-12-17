import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

export const SALARY_DECIMAL_PATTERN = /^[0-9]{1,14}(\.[0-9]{1,2})?$/;
export const MIN_SALARY_MINOR_UNITS = 1n;
export const MAX_SALARY_MINOR_UNITS = 9_999_999_999_999_999n;

/**
 * Parses an individual salary input string matching the backend rule (0.01..99999999999999.99, <= 2 fractional digits).
 * Never uses IEEE-754 floating-point math and never silently rounds.
 */
export function parseSalaryMinorUnits(raw: string | null | undefined): bigint | null {
  if (raw === null || raw === undefined) {
    return null;
  }
  const trimmed = raw.trim();
  if (!SALARY_DECIMAL_PATTERN.test(trimmed)) {
    return null;
  }
  const [integerPart, fractionPart = ''] = trimmed.split('.');
  const paddedFraction = fractionPart.padEnd(2, '0');
  const minor = BigInt(`${integerPart}${paddedFraction}`);
  if (minor < MIN_SALARY_MINOR_UNITS || minor > MAX_SALARY_MINOR_UNITS) {
    return null;
  }
  return minor;
}

/**
 * Parses arbitrary-size signed scale-2 decimal strings (such as pay report totals) into BigInt minor units.
 */
export function parseSignedDecimalMinorUnits(raw: string | null | undefined): bigint | null {
  if (raw === null || raw === undefined) {
    return null;
  }
  const trimmed = raw.trim();
  const match = /^(-?)([0-9]+)(?:\.([0-9]{1,2}))?$/.exec(trimmed);
  if (!match) {
    return null;
  }
  const sign = match[1] === '-' ? -1n : 1n;
  const integerPart = match[2];
  const paddedFraction = (match[3] ?? '').padEnd(2, '0');
  return sign * BigInt(`${integerPart}${paddedFraction}`);
}

/**
 * Compares two decimal numeric strings exactly without Number precision loss.
 */
export function compareDecimalStrings(left: string, right: string): number {
  const a = parseSignedDecimalMinorUnits(left);
  const b = parseSignedDecimalMinorUnits(right);
  if (a === null || b === null) {
    throw new Error('Cannot compare non-decimal numeric values');
  }
  if (a === b) {
    return 0;
  }
  return a < b ? -1 : 1;
}

/**
 * Normalizes a valid individual salary string cleanly (trimmed, canonical up to two decimals? preserves exact value).
 */
export function normalizeSalaryAmountInput(raw: string | null | undefined): string {
  return (raw ?? '').trim();
}

/**
 * Groups integer digits in an exact decimal string without passing through Number or CurrencyPipe.
 */
export function formatDecimalGrouping(raw: string | null | undefined, fallback = '—'): string {
  if (raw === null || raw === undefined) {
    return fallback;
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return fallback;
  }
  const match = /^(-?)([0-9]+)(?:\.([0-9]+))?$/.exec(trimmed);
  if (!match) {
    return trimmed;
  }
  const sign = match[1];
  const integerPart = match[2].replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  const fractionPart = match[3];
  return fractionPart !== undefined
    ? `${sign}${integerPart}.${fractionPart}`
    : `${sign}${integerPart}`;
}

export function formatMoney(
  amount: string | null | undefined,
  currency: string,
  fallback = '—',
): string {
  if (amount === null || amount === undefined || amount.trim() === '') {
    return fallback;
  }
  const formatted = formatDecimalGrouping(amount, fallback);
  return formatted === fallback ? fallback : `${currency} ${formatted}`;
}

export function formatSignedMoneyDelta(
  amount: string | null | undefined,
  currency: string,
  changeType: 'INITIAL' | 'INCREASE' | 'DECREASE',
  fallback = '—',
): string {
  if (amount === null || amount === undefined || amount.trim() === '' || changeType === 'INITIAL') {
    return fallback;
  }
  const trimmed = amount.trim();
  if (trimmed.startsWith('-')) {
    return `-${currency} ${formatDecimalGrouping(trimmed.slice(1))}`;
  }
  if (trimmed.startsWith('+')) {
    return `+${currency} ${formatDecimalGrouping(trimmed.slice(1))}`;
  }
  const prefix = changeType === 'DECREASE' ? '-' : '+';
  return `${prefix}${currency} ${formatDecimalGrouping(trimmed)}`;
}

export function formatSignedPercentage(
  percentage: string | null | undefined,
  changeType: 'INITIAL' | 'INCREASE' | 'DECREASE',
  fallback = '—',
): string {
  if (
    percentage === null ||
    percentage === undefined ||
    percentage.trim() === '' ||
    changeType === 'INITIAL'
  ) {
    return fallback;
  }
  const trimmed = percentage.trim();
  if (trimmed.startsWith('-') || trimmed.startsWith('+')) {
    return `${trimmed}%`;
  }
  const prefix = changeType === 'DECREASE' ? '-' : '+';
  return `${prefix}${trimmed}%`;
}

/**
 * Formats integer BigInt minor units into a canonical scale-2 decimal string without floating point.
 */
export function formatMinorUnits(minor: bigint): string {
  const negative = minor < 0n;
  const abs = negative ? -minor : minor;
  const integerPart = (abs / 100n).toString();
  const fractionPart = (abs % 100n).toString().padStart(2, '0');
  return `${negative ? '-' : ''}${integerPart}.${fractionPart}`;
}

/**
 * Angular ValidatorFn enforcing individual salary bounds (0.01..99999999999999.99) without rounding.
 */
export function salaryAmountValidator(options?: { required?: boolean }): ValidatorFn {
  const required = options?.required ?? false;
  return (control: AbstractControl<string | null>): ValidationErrors | null => {
    const raw = control.value;
    if (raw === null || raw === undefined || raw.trim() === '') {
      return required ? { required: 'Annual base pay is required' } : null;
    }
    const trimmed = raw.trim();
    if (!SALARY_DECIMAL_PATTERN.test(trimmed)) {
      return {
        decimalFormat:
          'Enter a positive decimal amount with up to 14 integer digits and 2 decimal places',
      };
    }
    const minor = parseSalaryMinorUnits(trimmed);
    if (minor === null) {
      return {
        salaryRange: 'Annual base pay must be between 0.01 and 99999999999999.99',
      };
    }
    return null;
  };
}
