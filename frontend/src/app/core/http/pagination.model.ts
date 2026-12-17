/**
 * Shared server-side pagination query parameters matching the backend contract.
 */
export interface PageQuery {
  readonly page?: number;
  readonly size?: number;
}

/**
 * Shared paginated REST response envelope returned by directory and salary-history endpoints.
 */
export interface PageResponse<T> {
  readonly items: readonly T[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
  readonly hasNext: boolean;
  readonly hasPrevious: boolean;
}
