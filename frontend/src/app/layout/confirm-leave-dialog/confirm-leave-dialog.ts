import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';

export interface ConfirmLeaveDialogData {
  readonly title: string;
  readonly message: string;
  readonly stayLabel?: string;
  readonly leaveLabel?: string;
}

@Component({
  selector: 'app-confirm-leave-dialog',
  imports: [MatDialogModule, MatButtonModule],
  template: `
    <h2 mat-dialog-title>{{ data.title }}</h2>
    <mat-dialog-content>
      <p class="dialog-message">{{ data.message }}</p>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-stroked-button type="button" [mat-dialog-close]="false">
        {{ data.stayLabel ?? 'Stay on page' }}
      </button>
      <button mat-flat-button color="warn" type="button" (click)="dialogRef.close(true)">
        {{ data.leaveLabel ?? 'Discard changes' }}
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .dialog-message {
      margin: 0;
      color: var(--acme-color-text-secondary);
      font-size: var(--acme-text-sm);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConfirmLeaveDialog {
  readonly dialogRef = inject(MatDialogRef<ConfirmLeaveDialog, boolean>);
  readonly data = inject<ConfirmLeaveDialogData>(MAT_DIALOG_DATA);
}
