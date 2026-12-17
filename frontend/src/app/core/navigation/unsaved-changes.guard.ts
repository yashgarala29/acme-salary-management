import { inject } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { CanDeactivateFn } from '@angular/router';
import { map } from 'rxjs';

import {
  ConfirmLeaveDialog,
  ConfirmLeaveDialogData,
} from '../../layout/confirm-leave-dialog/confirm-leave-dialog';
import { AuthStore } from '../auth/auth.store';

export interface HasUnsavedChanges {
  hasUnsavedChanges(): boolean;
}

export const unsavedChangesGuard: CanDeactivateFn<HasUnsavedChanges> = (component) => {
  const authStore = inject(AuthStore);
  if (!authStore.isAuthenticated() || !component.hasUnsavedChanges()) {
    return true;
  }

  const dialog = inject(MatDialog);
  const data: ConfirmLeaveDialogData = {
    title: 'Discard unsaved changes?',
    message: 'You have unsaved salary changes that will be lost if you leave this page.',
    stayLabel: 'Keep editing',
    leaveLabel: 'Discard changes',
  };

  return dialog
    .open<ConfirmLeaveDialog, ConfirmLeaveDialogData, boolean>(ConfirmLeaveDialog, {
      data,
      width: '420px',
      restoreFocus: true,
    })
    .afterClosed()
    .pipe(map((confirmed) => confirmed === true));
};
