import { Routes } from '@angular/router';

import { authGuard, guestOnlyGuard, rootRedirectGuard } from './core/auth/auth.guards';
import { unsavedChangesGuard } from './core/navigation/unsaved-changes.guard';
import { AppShell } from './layout/app-shell/app-shell';

export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    canActivate: [rootRedirectGuard],
    loadComponent: () => import('./layout/not-found/not-found').then((m) => m.NotFound),
  },
  {
    path: 'login',
    canActivate: [guestOnlyGuard],
    title: 'Sign in | ACME Pay',
    loadComponent: () => import('./features/auth/pages/login/login').then((m) => m.LoginPage),
  },
  {
    path: '',
    component: AppShell,
    canActivate: [authGuard],
    children: [
      {
        path: 'employees/new',
        canDeactivate: [unsavedChangesGuard],
        title: 'Register employee | ACME Pay',
        loadComponent: () =>
          import('./features/employees/pages/employee-register/employee-register').then(
            (m) => m.EmployeeRegisterPage,
          ),
      },
      {
        path: 'employees/:id/edit',
        canDeactivate: [unsavedChangesGuard],
        title: 'Edit employee | ACME Pay',
        loadComponent: () =>
          import('./features/employees/pages/employee-edit/employee-edit').then(
            (m) => m.EmployeeEditPage,
          ),
      },
      {
        path: 'employees/:id',
        canDeactivate: [unsavedChangesGuard],
        title: 'Employee details | ACME Pay',
        loadComponent: () =>
          import('./features/employees/pages/employee-detail/employee-detail').then(
            (m) => m.EmployeeDetailPage,
          ),
      },
      {
        path: 'employees',
        pathMatch: 'full',
        title: 'Employees | ACME Pay',
        loadComponent: () =>
          import('./features/employees/pages/employee-directory/employee-directory').then(
            (m) => m.EmployeeDirectoryPage,
          ),
      },
      {
        path: 'reports',
        title: 'Pay summary | ACME Pay',
        loadComponent: () =>
          import('./features/reports/pages/pay-summary/pay-summary').then((m) => m.PaySummaryPage),
      },
      {
        path: 'access-denied',
        title: 'Access denied | ACME Pay',
        loadComponent: () =>
          import('./layout/access-denied/access-denied').then((m) => m.AccessDenied),
      },
    ],
  },
  {
    path: '**',
    title: 'Page not found | ACME Pay',
    loadComponent: () => import('./layout/not-found/not-found').then((m) => m.NotFound),
  },
];
