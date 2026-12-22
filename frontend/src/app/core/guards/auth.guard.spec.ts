import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, RouterStateSnapshot, UrlTree } from '@angular/router';
import { AuthService, NotificationService, SHELL_ROUTES } from '../services';
import { roleGuard, staffAuthGuard, unauthenticatedOnlyGuard } from './auth.guard';

describe('Route Guards', () => {
  const dummyRoute = {} as ActivatedRouteSnapshot;
  const dummyState = { url: '/protected' } as RouterStateSnapshot;

  let authService: AuthService;
  let httpMock: HttpTestingController;
  let notifications: NotificationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: SHELL_ROUTES,
          useValue: {
            homeRoute: '/',
            loginRoute: '/staff-signin',
            customerDefaultRoute: '/my-requests',
            adminDefaultRoute: '/admin-home',
            technicianDefaultRoute: '/tech-home',
          },
        },
      ],
    });
    authService = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
    notifications = TestBed.inject(NotificationService);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('redirects unauthenticated users to configured login route and allows authenticated roles', () => {
    const unauthResult = TestBed.runInInjectionContext(() => staffAuthGuard(dummyRoute, dummyState));
    expect(unauthResult instanceof UrlTree).toBe(true);
    expect((unauthResult as UrlTree).toString()).toBe('/staff-signin');

    const unauthLoginAllowed = TestBed.runInInjectionContext(() =>
      unauthenticatedOnlyGuard(dummyRoute, dummyState),
    );
    expect(unauthLoginAllowed).toBe(true);

    // Sign in as TECHNICIAN
    authService.login({ email: 'tech1@techvisit.com', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tok',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    expect(TestBed.runInInjectionContext(() => staffAuthGuard(dummyRoute, dummyState))).toBe(true);
    expect(
      TestBed.runInInjectionContext(() => roleGuard('TECHNICIAN')(dummyRoute, dummyState)),
    ).toBe(true);

    const errorSpy = vi.spyOn(notifications, 'error');
    const adminCheck = TestBed.runInInjectionContext(() =>
      roleGuard('ADMIN')(dummyRoute, dummyState),
    );
    expect(adminCheck instanceof UrlTree).toBe(true);
    expect((adminCheck as UrlTree).toString()).toBe('/tech-home');
    expect(errorSpy).toHaveBeenCalledTimes(1);

    const guestRedirect = TestBed.runInInjectionContext(() =>
      unauthenticatedOnlyGuard(dummyRoute, dummyState),
    );
    expect(guestRedirect instanceof UrlTree).toBe(true);
    expect((guestRedirect as UrlTree).toString()).toBe('/tech-home');

    // Register without auto-login, then sign in as CUSTOMER
    authService.logout(false).subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null);
    authService
      .registerCustomer({
        fullName: 'Ananya Sharma',
        phone: '9876543210',
        email: 'ananya@example.test',
        password: 'password123',
        emailOtp: '482915',
        otpToken: 'signed-email-otp-token',
      })
      .subscribe();
    httpMock.expectOne('/api/auth/register').flush({
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    expect(authService.isAuthenticated()).toBe(false);

    authService.login({ email: 'ananya@example.test', password: 'password123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-tok',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });

    expect(
      TestBed.runInInjectionContext(() => roleGuard('CUSTOMER')(dummyRoute, dummyState)),
    ).toBe(true);
    const staffCheck = TestBed.runInInjectionContext(() =>
      roleGuard('ADMIN', 'TECHNICIAN')(dummyRoute, dummyState),
    );
    expect(staffCheck instanceof UrlTree).toBe(true);
    expect((staffCheck as UrlTree).toString()).toBe('/my-requests');
  });

  it('waits for pending session restoration before allowing or denying protected routes', async () => {
    authService.logout(false).subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null);

    const restorePromise = authService.restoreSession();
    expect(authService.restoring()).toBe(true);

    const guardPromise = TestBed.runInInjectionContext(() =>
      roleGuard('ADMIN')(dummyRoute, { url: '/dashboard' } as RouterStateSnapshot),
    );
    expect(guardPromise instanceof Promise).toBe(true);

    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'restored-admin-jwt',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });

    await restorePromise;
    expect(authService.restoring()).toBe(false);
    expect(await guardPromise).toBe(true);

    // Failed restore redirects unauthenticated visitors to login
    authService.logout(false).subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null);
    const failedRestore = authService.restoreSession();
    const deniedPromise = TestBed.runInInjectionContext(() =>
      roleGuard('CUSTOMER')(dummyRoute, { url: '/my-requests' } as RouterStateSnapshot),
    );
    httpMock.expectOne('/api/auth/refresh').flush({ message: 'No session' }, { status: 401, statusText: 'Unauthorized' });
    await failedRestore;
    const result = await deniedPromise;
    expect(result instanceof UrlTree).toBe(true);
    expect((result as UrlTree).toString()).toBe('/staff-signin');
  });
});
