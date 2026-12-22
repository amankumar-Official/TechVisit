import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, NgZone, computed, inject, signal } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { Router } from '@angular/router';
import {
  Observable,
  Subject,
  catchError,
  defaultIfEmpty,
  defer,
  finalize,
  firstValueFrom,
  from,
  map,
  of,
  shareReplay,
  switchMap,
  tap,
  throwError,
} from 'rxjs';
import {
  AuthMeResponse,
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
import { AUTH_RETRIED, SKIP_AUTH_REFRESH, backgroundHttpContext } from './http-context';
import { NotificationService } from './notification.service';

export const SESSION_REFRESH_LOCK = 'techvisit-session-refresh';
export const AUTH_BROADCAST_CHANNEL = 'techvisit-auth-channel';

interface AuthBroadcastMessage {
  type: 'LOGOUT';
  senderId: string;
  timestamp: number;
}

const PROTECTED_ROUTE_PREFIXES = [
  '/my-requests',
  '/book',
  '/workbench',
  '/job-cards',
  '/dashboard',
  '/technicians',
  '/inventory',
] as const;

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly config = inject(AppConfigService);
  private readonly notifications = inject(NotificationService);
  private readonly ngZone = inject(NgZone);
  private readonly destroyRef = inject(DestroyRef);
  private readonly dialog = inject(MatDialog, { optional: true });

  private readonly tabId = this.createTabId();
  private authChannel: BroadcastChannel | null = null;
  private readonly remoteLogoutSubject = new Subject<void>();

  // Kept strictly in memory per security contract (never persisted in Web Storage).
  private readonly sessionSignal = signal<AuthSession | null>(null);
  private readonly restoringSignal = signal<boolean>(false);
  private readonly loggingOutSignal = signal<boolean>(false);

  private inFlightRefresh$: Observable<AuthSession | null> | null = null;
  private inFlightLogout$: Observable<void> | null = null;
  private initialRestorePromise: Promise<void> | null = null;
  private expiredSessionFlag = false;
  // Incremented on confirmed local/remote logout so pending refreshes cannot reinstate a logged-out session.
  private authEpoch = 0;

  readonly session = this.sessionSignal.asReadonly();
  readonly restoring = this.restoringSignal.asReadonly();
  readonly loggingOut = this.loggingOutSignal.asReadonly();
  readonly remoteLogout$ = this.remoteLogoutSubject.asObservable();
  readonly isAuthenticated = computed(() => this.sessionSignal() !== null);
  readonly currentRole = computed<Role | null>(() => this.sessionSignal()?.role ?? null);
  readonly isAdmin = computed(() => this.currentRole() === 'ADMIN');
  readonly isTechnician = computed(() => this.currentRole() === 'TECHNICIAN');
  readonly isCustomer = computed(() => this.currentRole() === 'CUSTOMER');

  constructor() {
    this.initBroadcastChannel();
  }

  login(request: LoginRequest): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(this.config.apiUrl('/auth/login'), request, {
        withCredentials: true,
      })
      .pipe(
        tap((res) => {
          this.expiredSessionFlag = false;
          this.sessionSignal.set({
            token: res.token,
            email: res.email,
            fullName: res.fullName,
            role: res.role,
          });
        }),
      );
  }

  getMe(silent = true): Observable<AuthMeResponse> {
    return this.http.get<AuthMeResponse>(this.config.apiUrl('/auth/me'), {
      context: backgroundHttpContext(silent, silent),
    });
  }

  refreshAccessToken(silent = true): Observable<AuthSession | null> {
    if (this.inFlightRefresh$) {
      return this.inFlightRefresh$;
    }

    const hadSession = this.sessionSignal() !== null;
    const startEpoch = this.authEpoch;

    const refresh$ = this.withRefreshLock(() =>
      this.executeLockedRefresh(silent, startEpoch),
    ).pipe(
      catchError(() => {
        if (this.authEpoch === startEpoch) {
          this.expiredSessionFlag = hadSession;
          this.sessionSignal.set(null);
        }
        return of(null);
      }),
      finalize(() => {
        if (this.inFlightRefresh$ === refresh$) {
          this.inFlightRefresh$ = null;
        }
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );

    this.inFlightRefresh$ = refresh$;
    return refresh$;
  }

  private executeLockedRefresh(silent: boolean, startEpoch: number): Observable<AuthSession | null> {
    return defer(() => {
      if (this.authEpoch !== startEpoch) {
        return of(null);
      }
      return this.postRefresh(silent).pipe(
        catchError((err: unknown) => {
          if (
            err instanceof HttpErrorResponse &&
            err.status === 403 &&
            this.authEpoch === startEpoch
          ) {
            return this.fetchCsrfToken(silent).pipe(switchMap(() => this.postRefresh(silent)));
          }
          return throwError(() => err);
        }),
        map((res) => {
          if (this.authEpoch !== startEpoch) {
            return null;
          }
          this.expiredSessionFlag = false;
          const nextSession: AuthSession = {
            token: res.token,
            email: res.email,
            fullName: res.fullName,
            role: res.role,
          };
          this.sessionSignal.set(nextSession);
          return nextSession;
        }),
      );
    });
  }

  private postRefresh(silent: boolean): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(
      this.config.apiUrl('/auth/refresh'),
      {},
      {
        withCredentials: true,
        context: backgroundHttpContext(silent, silent)
          .set(SKIP_AUTH_REFRESH, true)
          .set(AUTH_RETRIED, true),
      },
    );
  }

  private fetchCsrfToken(silent: boolean): Observable<void> {
    return this.http.get<void>(this.config.apiUrl('/auth/csrf'), {
      withCredentials: true,
      context: backgroundHttpContext(silent, silent)
        .set(SKIP_AUTH_REFRESH, true)
        .set(AUTH_RETRIED, true),
    });
  }

  private withRefreshLock<T>(operation: () => Observable<T>): Observable<T> {
    const lockManager = typeof navigator !== 'undefined' ? navigator.locks : undefined;
    if (!lockManager || typeof lockManager.request !== 'function') {
      return operation();
    }
    return from(
      Promise.resolve(
        lockManager.request(SESSION_REFRESH_LOCK, () => firstValueFrom(operation())),
      ),
    );
  }

  restoreSession(): Promise<void> {
    if (this.initialRestorePromise) {
      return this.initialRestorePromise;
    }
    this.restoringSignal.set(true);
    const restorePromise = firstValueFrom(this.refreshAccessToken(true))
      .then(
        () => undefined,
        () => undefined,
      )
      .finally(() => {
        this.restoringSignal.set(false);
        if (this.initialRestorePromise === restorePromise) {
          this.initialRestorePromise = null;
        }
      });
    this.initialRestorePromise = restorePromise;
    return restorePromise;
  }

  getPendingRestore(): Promise<void> | null {
    return this.initialRestorePromise;
  }

  consumeExpiredSessionFlag(): boolean {
    const expired = this.expiredSessionFlag;
    this.expiredSessionFlag = false;
    return expired;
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
    this.expiredSessionFlag = false;
    this.sessionSignal.set(null);
  }

  redirectToLogin(returnUrl?: string | null): void {
    const target = this.config.routes.loginRoute;
    const safeReturnUrl =
      returnUrl && returnUrl.startsWith('/') && !returnUrl.startsWith('//') && returnUrl !== target
        ? returnUrl
        : null;
    if (this.router.url.split('?')[0] === target) {
      return;
    }
    if (safeReturnUrl) {
      void this.router.navigate([target], { queryParams: { returnUrl: safeReturnUrl } });
    } else {
      void this.router.navigateByUrl(target);
    }
  }

  logout(redirect = true): Observable<void> {
    if (this.inFlightLogout$) {
      return this.inFlightLogout$;
    }

    this.loggingOutSignal.set(true);
    const request$ = this.withRefreshLock(() =>
      this.http
        .post<void>(
          this.config.apiUrl('/auth/logout'),
          {},
          {
            withCredentials: true,
            context: backgroundHttpContext(true, false)
              .set(SKIP_AUTH_REFRESH, true)
              .set(AUTH_RETRIED, true),
          },
        )
        .pipe(defaultIfEmpty(undefined)),
    ).pipe(
      tap(() => {
        this.authEpoch++;
        this.inFlightRefresh$ = null;
        this.clearSession();
        this.dialog?.closeAll();
        this.broadcastLogout();
        this.notifications.info('Signed out of TechVisit.');
        if (redirect) {
          this.redirectToLogin();
        }
      }),
      catchError((err: unknown) => {
        const message = this.notifications.extractErrorMessage(
          err,
          'Unable to sign out right now. Please try again.',
        );
        this.notifications.error(message);
        return throwError(() => err);
      }),
      finalize(() => {
        this.loggingOutSignal.set(false);
        if (this.inFlightLogout$ === request$) {
          this.inFlightLogout$ = null;
        }
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );

    this.inFlightLogout$ = request$;
    return request$;
  }

  private initBroadcastChannel(): void {
    if (typeof BroadcastChannel === 'undefined') {
      return;
    }

    const channel = new BroadcastChannel(AUTH_BROADCAST_CHANNEL);
    channel.onmessage = (event: MessageEvent<unknown>) => {
      const payload = event.data as Partial<AuthBroadcastMessage> | null;
      if (!payload || payload.type !== 'LOGOUT' || payload.senderId === this.tabId) {
        return;
      }
      this.ngZone.run(() => this.handleRemoteLogout());
    };
    this.authChannel = channel;

    this.destroyRef.onDestroy(() => {
      channel.onmessage = null;
      channel.close();
      if (this.authChannel === channel) {
        this.authChannel = null;
      }
      this.remoteLogoutSubject.complete();
    });
  }

  private broadcastLogout(): void {
    if (!this.authChannel) {
      return;
    }
    const message: AuthBroadcastMessage = {
      type: 'LOGOUT',
      senderId: this.tabId,
      timestamp: Date.now(),
    };
    this.authChannel.postMessage(message);
  }

  private handleRemoteLogout(): void {
    this.authEpoch++;
    const shouldRedirect =
      this.sessionSignal() !== null || this.restoringSignal() || this.isProtectedRouteActive();
    this.inFlightRefresh$ = null;
    this.restoringSignal.set(false);
    this.loggingOutSignal.set(false);
    this.clearSession();
    this.dialog?.closeAll();
    this.remoteLogoutSubject.next();

    if (shouldRedirect) {
      this.notifications.info('You were signed out in another tab.');
      this.redirectToLogin();
    }
  }

  private isProtectedRouteActive(): boolean {
    const currentPath = this.router.url.split('?')[0];
    return PROTECTED_ROUTE_PREFIXES.some(
      (prefix) => currentPath === prefix || currentPath.startsWith(`${prefix}/`),
    );
  }

  private createTabId(): string {
    if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
      return crypto.randomUUID();
    }
    return `tab-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
  }
}
