export interface CatalogOption {
  readonly code: string;
  readonly label: string;
}

export interface CatalogsResponse {
  readonly countries: readonly CatalogOption[];
  readonly currencies: readonly CatalogOption[];
  readonly departments: readonly CatalogOption[];
}

export type SalaryChangeType = 'INITIAL' | 'INCREASE' | 'DECREASE';

/**
 * Backend employee DTO; annualAmount stays a decimal string to preserve exact scale-2 precision.
 */
export interface Employee {
  readonly id: string;
  readonly employeeCode: string;
  readonly displayName: string;
  readonly country: string;
  readonly department: string;
  readonly currency: string;
  readonly annualAmount: string;
  readonly version: number;
  readonly createdAt: string;
  readonly updatedAt: string;
}

/**
 * Backend salary history item; monetary values remain exact decimal strings or null for INITIAL.
 */
export interface SalaryChange {
  readonly version: number;
  readonly previousAmount: string | null;
  readonly newAmount: string;
  readonly currency: string;
  readonly changeAmount: string | null;
  readonly changePercentage: string | null;
  readonly changeType: SalaryChangeType;
  readonly reason: string;
  readonly changedBy: string;
  readonly changedAt: string;
}

export type EmployeeSortField =
  | 'employeeCode'
  | 'displayName'
  | 'country'
  | 'department'
  | 'annualAmount'
  | 'createdAt'
  | 'updatedAt';

export type SortDirection = 'ASC' | 'DESC';

export interface EmployeeSearchParams {
  readonly q?: string;
  readonly country?: string;
  readonly department?: string;
  readonly currency?: string;
  readonly minSalary?: string;
  readonly maxSalary?: string;
  readonly page: number;
  readonly size: number;
  readonly sort: EmployeeSortField;
  readonly direction: SortDirection;
}

export interface RegisterEmployeeRequest {
  readonly employeeCode: string;
  readonly displayName: string;
  readonly country: string;
  readonly department: string;
  readonly currency: string;
  readonly annualAmount: string;
}

export interface ReviseSalaryRequest {
  readonly annualAmount: string;
  readonly reason: string;
  readonly expectedVersion: number;
}

export interface EditEmployeeProfileRequest {
  readonly displayName: string;
  readonly country: string;
  readonly department: string;
  readonly expectedVersion: number;
}
