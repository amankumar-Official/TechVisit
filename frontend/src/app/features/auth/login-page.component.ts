import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthService, NotificationService } from '../../core/services';
import { indianPhoneValidator } from '../../shared/utils/formatters';

function passwordsMatchValidator(): ValidatorFn {
  return (group: AbstractControl): ValidationErrors | null => {
    const pass = group.get('password')?.value;
    const confirm = group.get('confirmPassword')?.value;
    if (!confirm) {
      return null;
    }
    return pass === confirm ? null : { passwordMismatch: true };
  };
}

@Component({
  selector: 'app-login-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    MatIconModule,
  ],
  templateUrl: './login-page.component.html',
  styleUrl: './login-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LoginPageComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly authService = inject(AuthService);
  private readonly notifications = inject(NotificationService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute, { optional: true });

  protected readonly isRegisterMode = signal<boolean>(
    this.route?.snapshot?.data?.['initialMode'] === 'register',
  );
  protected readonly hidePassword = signal<boolean>(true);
  protected readonly hideRegPassword = signal<boolean>(true);
  protected readonly submitting = signal<boolean>(false);
  protected readonly registerSubmitting = signal<boolean>(false);
  protected readonly loginError = signal<string | null>(null);
  protected readonly registerError = signal<string | null>(null);

  readonly loginForm = this.fb.group({
    email: this.fb.control('', [Validators.required, Validators.email]),
    password: this.fb.control('', [Validators.required]),
  });

  readonly registerForm = this.fb.group(
    {
      fullName: this.fb.control('', [Validators.required, Validators.maxLength(120)]),
      phone: this.fb.control('', [
        Validators.required,
        Validators.maxLength(20),
        indianPhoneValidator(),
      ]),
      email: this.fb.control('', [Validators.required, Validators.email, Validators.maxLength(180)]),
      password: this.fb.control('', [
        Validators.required,
        Validators.minLength(6),
        Validators.maxLength(100),
      ]),
      confirmPassword: this.fb.control('', [Validators.required]),
      verificationJobNumber: this.fb.control('', [Validators.maxLength(25)]),
      verificationTrackingCode: this.fb.control('', [Validators.maxLength(100)]),
    },
    { validators: passwordsMatchValidator() },
  );

  setRegisterMode(registerMode: boolean): void {
    this.isRegisterMode.set(registerMode);
    this.loginError.set(null);
    this.registerError.set(null);
  }

  onSubmit(): void {
    this.loginError.set(null);
    if (this.loginForm.invalid || this.submitting()) {
      this.loginForm.markAllAsTouched();
      return;
    }

    const raw = this.loginForm.getRawValue();
    this.submitting.set(true);
    this.authService
      .login({
        email: raw.email.trim(),
        password: raw.password,
      })
      .subscribe({
        next: (res) => {
          this.submitting.set(false);
          this.notifications.success(`Signed in as ${res.fullName}.`);
          const destination =
            res.role === 'ADMIN'
              ? '/dashboard'
              : res.role === 'TECHNICIAN'
                ? '/workbench'
                : '/my-requests';
          void this.router.navigateByUrl(destination);
        },
        error: (err) => {
          this.submitting.set(false);
          this.loginError.set(
            this.notifications.extractErrorMessage(err, 'Invalid email or password.'),
          );
        },
      });
  }

  onRegisterSubmit(): void {
    this.registerError.set(null);
    if (this.registerForm.invalid || this.registerSubmitting()) {
      this.registerForm.markAllAsTouched();
      return;
    }

    const raw = this.registerForm.getRawValue();
    this.registerSubmitting.set(true);
    this.authService
      .registerCustomer({
        fullName: raw.fullName.trim(),
        phone: raw.phone.trim(),
        email: raw.email.trim(),
        password: raw.password,
        verificationJobNumber: raw.verificationJobNumber.trim() || null,
        verificationTrackingCode: raw.verificationTrackingCode.trim() || null,
      })
      .subscribe({
        next: (res) => {
          this.registerSubmitting.set(false);
          this.registerForm.reset({
            fullName: '',
            phone: '',
            email: '',
            password: '',
            confirmPassword: '',
            verificationJobNumber: '',
            verificationTrackingCode: '',
          });
          this.setRegisterMode(false);
          this.loginForm.patchValue({ email: res.email, password: '' });
          this.notifications.success(
            `Account created for ${res.fullName}. Please sign in to continue.`,
          );
          if (this.router.url === '/register') {
            void this.router.navigateByUrl('/login');
          }
        },
        error: (err) => {
          this.registerSubmitting.set(false);
          this.registerError.set(
            this.notifications.extractErrorMessage(
              err,
              'Could not create customer account. Please review your details.',
            ),
          );
        },
      });
  }
}
