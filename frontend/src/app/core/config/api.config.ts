import { InjectionToken } from '@angular/core';

export const DEFAULT_API_BASE_URL = '/api/v1';

/**
 * Relative API base URL supporting the local dev proxy and same-origin production builds.
 */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => DEFAULT_API_BASE_URL,
});

export function buildApiUrl(baseUrl: string, endpointPath: string): string {
  const normalizedBase = baseUrl.endsWith('/') ? baseUrl.slice(0, -1) : baseUrl;
  const normalizedPath = endpointPath.startsWith('/') ? endpointPath : `/${endpointPath}`;
  return `${normalizedBase}${normalizedPath}`;
}
