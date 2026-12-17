import { AbstractControl, ValidationErrors } from '@angular/forms';

export function displayNameValidator(control: AbstractControl<string>): ValidationErrors | null {
  const raw = control.value ?? '';
  if (raw.includes('\0')) {
    return { message: 'Display name contains unsupported characters' };
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return { message: 'Employee name is required' };
  }
  return [...trimmed].length > 100
    ? { message: 'Employee name must be at most 100 characters' }
    : null;
}

export function requiredCatalogValidator(label: string) {
  return (control: AbstractControl<string>): ValidationErrors | null =>
    !control.value?.trim() ? { message: `${label} is required` } : null;
}
