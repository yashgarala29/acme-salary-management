import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API_BASE_URL, buildApiUrl } from '../../../core/config/api.config';
import { PageResponse } from '../../../core/http/pagination.model';
import {
  Employee,
  EditEmployeeProfileRequest,
  EmployeeSearchParams,
  RegisterEmployeeRequest,
  ReviseSalaryRequest,
  SalaryChange,
} from '../models/employee.models';

@Injectable({ providedIn: 'root' })
export class EmployeeApiService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  searchEmployees(query: EmployeeSearchParams): Observable<PageResponse<Employee>> {
    let params = new HttpParams()
      .set('page', String(query.page))
      .set('size', String(query.size))
      .set('sort', query.sort)
      .set('direction', query.direction);

    const trimmedSearch = query.q?.trim();
    if (trimmedSearch) {
      params = params.set('q', trimmedSearch);
    }
    if (query.country) {
      params = params.set('country', query.country);
    }
    if (query.department) {
      params = params.set('department', query.department);
    }
    if (query.currency) {
      params = params.set('currency', query.currency);
      const min = query.minSalary?.trim();
      const max = query.maxSalary?.trim();
      if (min) {
        params = params.set('minSalary', min);
      }
      if (max) {
        params = params.set('maxSalary', max);
      }
    }

    return this.http.get<PageResponse<Employee>>(buildApiUrl(this.apiBaseUrl, '/employees'), {
      params,
    });
  }

  registerEmployee(payload: RegisterEmployeeRequest): Observable<Employee> {
    return this.http.post<Employee>(buildApiUrl(this.apiBaseUrl, '/employees'), payload);
  }

  getEmployee(id: string): Observable<Employee> {
    return this.http.get<Employee>(
      buildApiUrl(this.apiBaseUrl, `/employees/${encodeURIComponent(id)}`),
    );
  }

  updateEmployeeProfile(id: string, payload: EditEmployeeProfileRequest): Observable<Employee> {
    return this.http.put<Employee>(
      buildApiUrl(this.apiBaseUrl, `/employees/${encodeURIComponent(id)}/profile`),
      payload,
    );
  }

  reviseSalary(id: string, payload: ReviseSalaryRequest): Observable<Employee> {
    return this.http.post<Employee>(
      buildApiUrl(this.apiBaseUrl, `/employees/${encodeURIComponent(id)}/salary-revisions`),
      payload,
    );
  }

  getSalaryHistory(id: string, page = 0, size = 25): Observable<PageResponse<SalaryChange>> {
    const params = new HttpParams().set('page', String(page)).set('size', String(size));
    return this.http.get<PageResponse<SalaryChange>>(
      buildApiUrl(this.apiBaseUrl, `/employees/${encodeURIComponent(id)}/salary-history`),
      { params },
    );
  }
}
