import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';

import { AuthStore } from '../../core/auth/auth.store';

@Component({
  selector: 'app-not-found',
  imports: [MatButtonModule, RouterLink],
  template: `
    <main id="main-content" class="acme-page" tabindex="-1" aria-labelledby="not-found-heading">
      <div class="acme-surface-card not-found-panel">
        <p class="not-found-eyebrow">404</p>
        <h1 id="not-found-heading" class="acme-page-title">Page not found</h1>
        <p class="not-found-copy">The requested route does not exist in ACME Pay.</p>
        <div class="not-found-actions">
          @if (authStore.isAuthenticated()) {
            <a mat-flat-button color="primary" routerLink="/employees">Go to Employees</a>
          } @else {
            <a mat-flat-button color="primary" routerLink="/login">Go to Sign in</a>
          }
        </div>
      </div>
    </main>
  `,
  styles: `
    .not-found-panel {
      max-width: 520px;
      margin: var(--acme-space-6) auto;
      padding: var(--acme-space-6);
    }
    .not-found-eyebrow {
      margin: 0 0 var(--acme-space-2);
      color: var(--acme-color-primary);
      font-size: var(--acme-text-xs);
      font-weight: 700;
      letter-spacing: 0.05em;
      text-transform: uppercase;
    }
    .not-found-copy {
      margin: var(--acme-space-3) 0 0;
      color: var(--acme-color-text-secondary);
      font-size: var(--acme-text-sm);
    }
    .not-found-actions {
      margin-top: var(--acme-space-5);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotFound {
  readonly authStore = inject(AuthStore);
}
