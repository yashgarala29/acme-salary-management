import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';

import { AuthStore } from '../auth/auth.store';
import { API_BASE_URL, DEFAULT_API_BASE_URL } from '../config/api.config';
import { CatalogStore } from './catalog.store';

describe('CatalogStore session caching', () => {
  let catalogStore: CatalogStore;
  let authStore: AuthStore;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'login', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: API_BASE_URL, useValue: DEFAULT_API_BASE_URL },
      ],
    });
    catalogStore = TestBed.inject(CatalogStore);
    authStore = TestBed.inject(AuthStore);
    httpMock = TestBed.inject(HttpTestingController);
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  });

  afterEach(() => {
    httpMock.verify();
  });

  function signIn(): void {
    authStore.login({ username: 'reviewer', password: 'secret' }).subscribe();
    httpMock
      .expectOne('/api/v1/auth/login')
      .flush({ accessToken: 'tok', tokenType: 'Bearer', expiresIn: 900 });
    httpMock.expectOne('/api/v1/session').flush({ actor: 'reviewer' });
  }

  it('deduplicates concurrent GET /catalogs calls, supports retry, and clears on logout', () => {
    signIn();

    let count = 0;
    catalogStore.ensureLoaded().subscribe({ next: () => count++, error: () => void 0 });
    catalogStore.ensureLoaded().subscribe({ next: () => count++, error: () => void 0 });

    const firstReq = httpMock.expectOne('/api/v1/catalogs');
    firstReq.flush({ message: 'db error' }, { status: 503, statusText: 'Unavailable' });
    expect(catalogStore.error()).toBeTruthy();

    catalogStore.retry();
    const retryReq = httpMock.expectOne('/api/v1/catalogs');
    retryReq.flush({
      countries: [{ code: 'IN', label: 'India' }],
      currencies: [{ code: 'INR', label: 'Indian Rupee' }],
      departments: [{ code: 'ENG', label: 'Engineering' }],
    });

    // Cached reads emit without HTTP round-trips.
    catalogStore.ensureLoaded().subscribe(() => count++);
    expect(count).toBe(1);
    expect(catalogStore.countryLabel('IN')).toBe('India');
    expect(catalogStore.departmentLabel('UNKNOWN')).toBe('UNKNOWN');

    authStore.logout();
    httpMock
      .expectOne('/api/v1/auth/logout')
      .flush(null, { status: 204, statusText: 'No Content' });
    TestBed.flushEffects();

    expect(catalogStore.countries()).toEqual([]);
    expect(catalogStore.catalogs()).toBeNull();
  });
});
