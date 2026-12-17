import { FormControl } from '@angular/forms';

import {
  compareDecimalStrings,
  formatDecimalGrouping,
  formatMoney,
  formatSignedMoneyDelta,
  formatSignedPercentage,
  parseSalaryMinorUnits,
  parseSignedDecimalMinorUnits,
  salaryAmountValidator,
} from './decimal-money';

describe('decimal-money exact string and BigInt utilities', () => {
  it('parses individual salary bounds accurately without Number rounding', () => {
    expect(parseSalaryMinorUnits('0.01')).toBe(1n);
    expect(parseSalaryMinorUnits('600000')).toBe(60_000_000n);
    expect(parseSalaryMinorUnits('600000.5')).toBe(60_000_050n);
    expect(parseSalaryMinorUnits('99999999999999.99')).toBe(9_999_999_999_999_999n);

    expect(parseSalaryMinorUnits('0')).toBeNull();
    expect(parseSalaryMinorUnits('0.00')).toBeNull();
    expect(parseSalaryMinorUnits('-10.00')).toBeNull();
    expect(parseSalaryMinorUnits('1.001')).toBeNull();
    expect(parseSalaryMinorUnits('1,000.00')).toBeNull();
    expect(parseSalaryMinorUnits('1e6')).toBeNull();
    expect(parseSalaryMinorUnits('100000000000000.00')).toBeNull();
  });

  it('compares arbitrarily large totals exceeding Number.MAX_SAFE_INTEGER', () => {
    expect(compareDecimalStrings('600000', '600000.00')).toBe(0);
    expect(compareDecimalStrings('99999999999999990.00', '99999999999999991.00')).toBe(-1);
    expect(compareDecimalStrings('100.01', '100.00')).toBe(1);
    expect(parseSignedDecimalMinorUnits('99999999999999990.00')).toBe(9_999_999_999_999_999_000n);
  });

  it('formats decimals, currency codes, negative signs, and nulls cleanly as strings', () => {
    expect(formatDecimalGrouping('99999999999999990.00')).toBe('99,999,999,999,999,990.00');
    expect(formatDecimalGrouping(null)).toBe('—');
    expect(formatMoney('720000.00', 'INR')).toBe('INR 720,000.00');
    expect(formatSignedMoneyDelta('120000.00', 'INR', 'INCREASE')).toBe('+INR 120,000.00');
    expect(formatSignedMoneyDelta('-500.25', 'USD', 'DECREASE')).toBe('-USD 500.25');
    expect(formatSignedMoneyDelta(null, 'GBP', 'INITIAL')).toBe('—');
    expect(formatSignedPercentage('0.00', 'DECREASE')).toBe('-0.00%');
    expect(formatSignedPercentage('20.00', 'INCREASE')).toBe('+20.00%');
    expect(formatSignedPercentage(null, 'INITIAL')).toBe('—');
  });

  it('validates reactive controls cleanly without truncating excess precision', () => {
    const requiredControl = new FormControl<string | null>(
      '',
      salaryAmountValidator({ required: true }),
    );
    expect(requiredControl.errors).toHaveProperty('required');

    requiredControl.setValue('1.005');
    expect(requiredControl.errors).toHaveProperty('decimalFormat');

    requiredControl.setValue('0.00');
    expect(requiredControl.errors).toHaveProperty('salaryRange');

    requiredControl.setValue('99999999999999.99');
    expect(requiredControl.errors).toBeNull();
  });
});
