import { Pipe, PipeTransform } from '@angular/core';

import { formatDecimalGrouping, formatMoney } from '../money/decimal-money';

@Pipe({
  name: 'decimalMoney',
  pure: true,
})
export class DecimalMoneyPipe implements PipeTransform {
  transform(value: string | null | undefined, currency?: string, fallback = '—'): string {
    return currency
      ? formatMoney(value, currency, fallback)
      : formatDecimalGrouping(value, fallback);
  }
}
