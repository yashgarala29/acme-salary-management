import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { AuthStore, sanitizeReturnUrl } from './auth.store';

export const authGuard: CanActivateFn = (_route, state) => {
  const authStore = inject(AuthStore);
  if (authStore.isAuthenticated()) {
    return true;
  }
  const router = inject(Router);
  const returnUrl = sanitizeReturnUrl(state.url);
  return router.createUrlTree(['/login'], {
    queryParams: returnUrl !== '/employees' ? { returnUrl } : undefined,
  });
};

export const guestOnlyGuard: CanActivateFn = () => {
  const authStore = inject(AuthStore);
  if (!authStore.isAuthenticated()) {
    return true;
  }
  return inject(Router).createUrlTree(['/employees']);
};

export const rootRedirectGuard: CanActivateFn = () => {
  const authStore = inject(AuthStore);
  const router = inject(Router);
  return router.createUrlTree([authStore.isAuthenticated() ? '/employees' : '/login']);
};
