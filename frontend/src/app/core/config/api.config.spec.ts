import { TestBed } from '@angular/core/testing';

import { appConfig } from '../../app.config';
import { API_BASE_URL, buildApiUrl, DEFAULT_API_BASE_URL } from './api.config';

describe('API configuration', () => {
  it('provides relative /api/v1 base URL by default and in appConfig', () => {
    TestBed.configureTestingModule({
      providers: [appConfig.providers],
    });

    expect(DEFAULT_API_BASE_URL).toBe('/api/v1');
    expect(TestBed.inject(API_BASE_URL)).toBe('/api/v1');
  });

  it('normalizes slashes when constructing endpoint paths', () => {
    expect(buildApiUrl('/api/v1', 'employees')).toBe('/api/v1/employees');
    expect(buildApiUrl('/api/v1/', '/catalogs')).toBe('/api/v1/catalogs');
  });
});
