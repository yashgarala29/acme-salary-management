import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Router } from '@angular/router';
import { finalize } from 'rxjs';

import { AuthStore, sanitizeReturnUrl } from '../../../../core/auth/auth.store';
import { classifyHttpError } from '../../../../core/http/http-error.util';

const USERNAME_PATTERN = /^[a-zA-Z0-9._-]{1,64}$/;
const MAX_USERNAME_LENGTH = 64;
const MAX_PASSWORD_BYTES = 72;
const utf8Encoder = new TextEncoder();

function usernameValidator(control: AbstractControl<string>): ValidationErrors | null {
  const raw = control.value ?? '';
  const trimmed = raw.trim();
  if (!trimmed) {
    return { message: 'Username is required' };
  }
  if (trimmed.length > MAX_USERNAME_LENGTH) {
    return { message: 'Username must be at most 64 characters' };
  }
  if (!USERNAME_PATTERN.test(trimmed)) {
    return {
      message: 'Use only letters, digits, dots, underscores, or hyphens',
    };
  }
  return null;
}

function passwordValidator(control: AbstractControl<string>): ValidationErrors | null {
  const raw = control.value ?? '';
  if (raw.length === 0) {
    return { message: 'Password is required' };
  }
  if (raw.includes('\0')) {
    return { message: 'Password contains unsupported characters' };
  }
  if (utf8Encoder.encode(raw).length > MAX_PASSWORD_BYTES) {
    return { message: 'Password must be at most 72 UTF-8 bytes' };
  }
  return null;
}

@Component({
  selector: 'app-login-page',
  imports: [ReactiveFormsModule, MatFormFieldModule, MatInputModule, MatButtonModule],
  templateUrl: './login.html',
  styleUrl: './login.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoginPage {
  private readonly authStore = inject(AuthStore);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  readonly showPassword = signal(false);
  readonly submitting = signal(false);
  readonly formError = signal<string | null>(null);
  readonly throttleRemainingSeconds = signal(0);
  readonly sessionNotice = this.authStore.notice;
  readonly submitDisabled = computed(
    () => this.submitting() || this.throttleRemainingSeconds() > 0,
  );

  readonly form = new FormGroup({
    username: new FormControl('', {
      nonNullable: true,
      validators: [usernameValidator],
    }),
    password: new FormControl('', {
      nonNullable: true,
      validators: [passwordValidator],
    }),
  });

  private throttleTimerId: ReturnType<typeof setInterval> | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => this.stopThrottleCountdown());
  }

  togglePasswordVisibility(): void {
    this.showPassword.update((current) => !current);
  }

  fieldError(name: 'username' | 'password'): string | null {
    const control = this.form.controls[name];
    if (!control.invalid || (!control.touched && !control.dirty)) {
      return null;
    }
    const serverMessage = control.errors?.['server'];
    if (typeof serverMessage === 'string' && serverMessage.length > 0) {
      return serverMessage;
    }
    const clientMessage = control.errors?.['message'];
    return typeof clientMessage === 'string' ? clientMessage : null;
  }

  submit(): void {
    if (this.submitDisabled()) {
      return;
    }
    this.formError.set(null);
    this.authStore.clearNotice();
    this.form.markAllAsTouched();
    if (this.form.invalid) {
      return;
    }

    const username = this.form.controls.username.value.trim();
    const password = this.form.controls.password.value;
    this.submitting.set(true);

    this.authStore
      .login({ username, password })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.submitting.set(false)),
      )
      .subscribe({
        next: () => {
          this.stopThrottleCountdown();
          const returnUrl = sanitizeReturnUrl(this.route.snapshot.queryParamMap.get('returnUrl'));
          void this.router.navigateByUrl(returnUrl);
        },
        error: (error: unknown) => {
          this.handleLoginError(error);
        },
      });
  }

  private handleLoginError(error: unknown): void {
    const classified = classifyHttpError(error);
    if (classified.kind === 'validation') {
      this.applyFieldError('username', classified.fieldErrors['username']);
      this.applyFieldError('password', classified.fieldErrors['password']);
      this.formError.set(classified.message);
      return;
    }
    if (classified.kind === 'unauthenticated') {
      this.formError.set('Invalid username or password.');
      return;
    }
    if (classified.kind === 'throttled') {
      const seconds = classified.retryAfterSeconds ?? 60;
      this.startThrottleCountdown(seconds);
      this.formError.set(classified.message);
      return;
    }
    this.formError.set(classified.message);
  }

  private applyFieldError(field: 'username' | 'password', message: string | undefined): void {
    if (!message) {
      return;
    }
    const control = this.form.controls[field];
    control.setErrors({ ...(control.errors ?? {}), server: message });
    control.markAsTouched();
  }

  private startThrottleCountdown(seconds: number): void {
    this.stopThrottleCountdown();
    const expiresAtMs = Date.now() + Math.max(1, seconds) * 1000;
    this.throttleRemainingSeconds.set(Math.max(1, seconds));

    this.throttleTimerId = setInterval(() => {
      const remaining = Math.ceil((expiresAtMs - Date.now()) / 1000);
      if (remaining <= 0) {
        this.stopThrottleCountdown();
      } else {
        this.throttleRemainingSeconds.set(remaining);
      }
    }, 1000);
  }

  private stopThrottleCountdown(): void {
    if (this.throttleTimerId !== null) {
      clearInterval(this.throttleTimerId);
      this.throttleTimerId = null;
    }
    this.throttleRemainingSeconds.set(0);
  }
}
