export interface PaySummaryQuery {
  readonly country?: string;
  readonly department?: string;
  readonly currency?: string;
}

/**
 * Exact per-currency summary returned by GET /api/v1/reports/pay-summary.
 * Monetary fields stay exact decimal strings because report totals can exceed individual salary bounds.
 */
export interface PaySummaryGroup {
  readonly currency: string;
  readonly employeeCount: number;
  readonly totalAnnualPay: string;
  readonly minAnnualPay: string;
  readonly averageAnnualPay: string;
  readonly maxAnnualPay: string;
}

export interface PaySummaryResponse {
  readonly groups: readonly PaySummaryGroup[];
}
