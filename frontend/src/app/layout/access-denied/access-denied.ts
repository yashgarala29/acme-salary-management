import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterLink } from '@angular/router';

import { AuthStore } from '../../core/auth/auth.store';

@Component({
  selector: 'app-access-denied',
  imports: [MatButtonModule, RouterLink],
  template: `
    <section class="acme-page" aria-labelledby="access-denied-heading">
      <div class="acme-surface-card access-panel">
        <p class="access-eyebrow">403 Forbidden</p>
        <h1 id="access-denied-heading" class="acme-page-title">Access denied</h1>
        <p class="access-copy">
          Your current account does not have the required HR permissions to access salary records.
        </p>
        <div class="access-actions">
          <a mat-stroked-button routerLink="/employees">Back to directory</a>
          <button mat-flat-button color="primary" type="button" (click)="authStore.logout()">
            Sign in with another account
          </button>
        </div>
      </div>
    </section>
  `,
  styles: `
    .access-panel {
      max-width: 560px;
      margin: var(--acme-space-6) auto;
      padding: var(--acme-space-6);
    }
    .access-eyebrow {
      margin: 0 0 var(--acme-space-2);
      color: var(--acme-color-error);
      font-size: var(--acme-text-xs);
      font-weight: 700;
      letter-spacing: 0.05em;
      text-transform: uppercase;
    }
    .access-copy {
      margin: var(--acme-space-3) 0 0;
      color: var(--acme-color-text-secondary);
      font-size: var(--acme-text-sm);
    }
    .access-actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--acme-space-3);
      margin-top: var(--acme-space-5);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AccessDenied {
  readonly authStore = inject(AuthStore);
}
