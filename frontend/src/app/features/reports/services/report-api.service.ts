import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { API_BASE_URL, buildApiUrl } from '../../../core/config/api.config';
import { PaySummaryQuery, PaySummaryResponse } from '../models/pay-summary.models';

@Injectable({ providedIn: 'root' })
export class ReportApiService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getPaySummary(query: PaySummaryQuery): Observable<PaySummaryResponse> {
    let params = new HttpParams();
    if (query.country?.trim()) {
      params = params.set('country', query.country.trim());
    }
    if (query.department?.trim()) {
      params = params.set('department', query.department.trim());
    }
    if (query.currency?.trim()) {
      params = params.set('currency', query.currency.trim());
    }
    return this.http.get<PaySummaryResponse>(buildApiUrl(this.apiBaseUrl, '/reports/pay-summary'), {
      params,
    });
  }
}
