import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, tap } from 'rxjs';
import {
  AuthSession,
  LoginRequest,
  LoginResponse,
  RegisterCustomerRequest,
  RegisterCustomerResponse,
  Role,
  SendEmailOtpRequest,
  SendEmailOtpResponse,
} from '../models';
import { AppConfigService } from './app-config.service';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly config = inject(AppConfigService);

  // Kept strictly in memory per security contract (never persisted in Web Storage).
  private readonly sessionSignal = signal<AuthSession | null>(null);

  readonly session = this.sessionSignal.asReadonly();
  readonly isAuthenticated = computed(() => this.sessionSignal() !== null);
  readonly currentRole = computed<Role | null>(() => this.sessionSignal()?.role ?? null);
  readonly isAdmin = computed(() => this.currentRole() === 'ADMIN');
  readonly isTechnician = computed(() => this.currentRole() === 'TECHNICIAN');
  readonly isCustomer = computed(() => this.currentRole() === 'CUSTOMER');

  login(request: LoginRequest): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(this.config.apiUrl('/auth/login'), request).pipe(
      tap((res) => {
        this.sessionSignal.set({
          token: res.token,
          email: res.email,
          fullName: res.fullName,
          role: res.role,
        });
      }),
    );
  }

  sendRegistrationEmailOtp(request: SendEmailOtpRequest): Observable<SendEmailOtpResponse> {
    return this.http.post<SendEmailOtpResponse>(
      this.config.apiUrl('/auth/register/email-otp'),
      request,
    );
  }

  registerCustomer(request: RegisterCustomerRequest): Observable<RegisterCustomerResponse> {
    return this.http.post<RegisterCustomerResponse>(this.config.apiUrl('/auth/register'), request);
  }

  getAccessToken(): string | null {
    return this.sessionSignal()?.token ?? null;
  }

  hasAnyRole(allowedRoles: readonly Role[]): boolean {
    const role = this.currentRole();
    return role !== null && allowedRoles.includes(role);
  }

  defaultLandingRoute(): string {
    const role = this.currentRole();
    if (role === 'ADMIN') {
      return this.config.routes.adminDefaultRoute;
    }
    if (role === 'TECHNICIAN') {
      return this.config.routes.technicianDefaultRoute;
    }
    if (role === 'CUSTOMER') {
      return this.config.routes.customerDefaultRoute ?? this.config.routes.homeRoute;
    }
    return this.config.routes.homeRoute;
  }

  clearSession(): void {
    this.sessionSignal.set(null);
  }

  logout(redirect = true): void {
    this.clearSession();
    if (redirect) {
      const target = this.config.routes.loginRoute;
      if (this.router.url !== target) {
        void this.router.navigateByUrl(target);
      }
    }
  }
}
