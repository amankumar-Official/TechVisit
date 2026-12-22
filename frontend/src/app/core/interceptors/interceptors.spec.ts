import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor, errorInterceptor, loadingInterceptor } from './index';
import {
  AuthService,
  backgroundHttpContext,
  LoadingService,
  NotificationService,
  SHELL_ROUTES,
} from '../services';

describe('HTTP Interceptors (Auth, Loading, Error)', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let authService: AuthService;
  let loadingService: LoadingService;
  let notifications: NotificationService;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', children: [] },
          { path: 'staff-signin', children: [] },
        ]),
        provideHttpClient(withInterceptors([loadingInterceptor, errorInterceptor, authInterceptor])),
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
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
    loadingService = TestBed.inject(LoadingService);
    notifications = TestBed.inject(NotificationService);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('attaches bearer token only to protected API endpoints and never to public, login, or third-party URLs', () => {
    authService.login({ email: 'admin@techvisit.com', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'secret-jwt-123',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });

    http.get('/api/job-cards').subscribe();
    const staffReq = httpMock.expectOne('/api/job-cards');
    expect(staffReq.request.headers.get('Authorization')).toBe('Bearer secret-jwt-123');
    staffReq.flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });

    http.get('/api/public/track/TV-2026-0001').subscribe();
    const publicReq = httpMock.expectOne('/api/public/track/TV-2026-0001');
    expect(publicReq.request.headers.has('Authorization')).toBe(false);
    publicReq.flush({});

    http.get('/api/public/reviews').subscribe();
    const publicReviewsReq = httpMock.expectOne('/api/public/reviews');
    expect(publicReviewsReq.request.headers.has('Authorization')).toBe(false);
    publicReviewsReq.flush([]);

    http.get('/api/reviews').subscribe();
    const authReviewsReq = httpMock.expectOne('/api/reviews');
    expect(authReviewsReq.request.headers.get('Authorization')).toBe('Bearer secret-jwt-123');
    authReviewsReq.flush([]);

    http.post('/api/reviews/7/vote', { helpful: true }).subscribe();
    const voteReq = httpMock.expectOne('/api/reviews/7/vote');
    expect(voteReq.request.headers.get('Authorization')).toBe('Bearer secret-jwt-123');
    voteReq.flush({});

    http.get('/api/customer/bookings').subscribe();
    const customerReq = httpMock.expectOne('/api/customer/bookings');
    expect(customerReq.request.headers.get('Authorization')).toBe('Bearer secret-jwt-123');
    customerReq.flush([]);

    http.post('/api/auth/register/email-otp', {}).subscribe();
    const otpReq = httpMock.expectOne('/api/auth/register/email-otp');
    expect(otpReq.request.headers.has('Authorization')).toBe(false);
    otpReq.flush({});

    http.post('/api/auth/register', {}).subscribe();
    const registerReq = httpMock.expectOne('/api/auth/register');
    expect(registerReq.request.headers.has('Authorization')).toBe(false);
    registerReq.flush({});

    http.get('https://third-party.example/api/job-cards').subscribe();
    const externalReq = httpMock.expectOne('https://third-party.example/api/job-cards');
    expect(externalReq.request.headers.has('Authorization')).toBe(false);
    externalReq.flush({});
  });

  it('tracks overlapping HTTP requests accurately via loading counter', () => {
    expect(loadingService.isLoading()).toBe(false);

    http.get('/api/public/slots?date=2026-12-20').subscribe();
    http.get('/api/public/slots?date=2026-12-21').subscribe();

    expect(loadingService.activeRequests()).toBe(2);
    expect(loadingService.isLoading()).toBe(true);

    const reqs = httpMock.match((r) => r.url.startsWith('/api/public/slots'));
    expect(reqs.length).toBe(2);

    reqs[0].flush([]);
    expect(loadingService.activeRequests()).toBe(1);
    expect(loadingService.isLoading()).toBe(true);

    reqs[1].flush([]);
    expect(loadingService.activeRequests()).toBe(0);
    expect(loadingService.isLoading()).toBe(false);
  });

  it('clears session on 401, avoids redirect loop on 403, suppresses silent reads, and decodes Blob JSON errors', async () => {
    const errorSpy = vi.spyOn(notifications, 'error');
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    authService.login({ email: 'tech1@techvisit.com', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-token',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    // Silent background read should not show snackbar
    http.get('/api/job-cards/available', { context: backgroundHttpContext(true, false) }).subscribe({
      error: () => {
        // expected
      },
    });
    httpMock
      .expectOne('/api/job-cards/available')
      .flush({ message: 'Temporary error' }, { status: 500, statusText: 'Server Error' });
    expect(errorSpy).not.toHaveBeenCalled();

    // 403 Forbidden should notify without logging out or redirecting
    http.get('/api/dashboard/summary').subscribe({
      error: () => {
        // expected
      },
    });
    httpMock
      .expectOne('/api/dashboard/summary')
      .flush({ message: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    expect(authService.isAuthenticated()).toBe(true);
    expect(navSpy).not.toHaveBeenCalled();
    expect(errorSpy).toHaveBeenCalledTimes(1);

    // Blob JSON error should be parsed into readable message
    let blobErr: HttpErrorResponse | undefined;
    http.get('/api/job-cards/1/invoice', { responseType: 'blob' }).subscribe({
      error: (err: HttpErrorResponse) => {
        blobErr = err;
      },
    });
    const blobPayload = new Blob([JSON.stringify({ message: 'Invoice only available after closure.' })], {
      type: 'application/json',
    });
    httpMock
      .expectOne('/api/job-cards/1/invoice')
      .flush(blobPayload, { status: 409, statusText: 'Conflict' });
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(blobErr?.error?.message).toBe('Invoice only available after closure.');

    // 401 on protected endpoint triggers single refresh attempt; when refresh fails, clears session and redirects
    http.get('/api/job-cards').subscribe({
      error: () => {
        // expected
      },
    });
    httpMock
      .expectOne('/api/job-cards')
      .flush({ message: 'Expired token' }, { status: 401, statusText: 'Unauthorized' });
    httpMock
      .expectOne('/api/auth/refresh')
      .flush({ message: 'Refresh expired' }, { status: 401, statusText: 'Unauthorized' });
    expect(authService.isAuthenticated()).toBe(false);
    expect(navSpy).toHaveBeenCalledWith('/staff-signin');
  });

  it('shares one refresh request across simultaneous 401 responses, retries once, and never uses web storage', () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'stale-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    let result1: unknown;
    let result2: unknown;
    http.get('/api/job-cards').subscribe((res) => (result1 = res));
    http.get('/api/spare-parts').subscribe((res) => (result2 = res));

    const firstCalls = [
      httpMock.expectOne('/api/job-cards'),
      httpMock.expectOne('/api/spare-parts'),
    ];
    firstCalls[0].flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });
    firstCalls[1].flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });

    // Only ONE /api/auth/refresh call must fire across concurrent 401s
    const refreshReq = httpMock.expectOne('/api/auth/refresh');
    expect(refreshReq.request.withCredentials).toBe(true);
    refreshReq.flush({
      token: 'renewed-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const retriedJobs = httpMock.expectOne('/api/job-cards');
    const retriedParts = httpMock.expectOne('/api/spare-parts');
    expect(retriedJobs.request.headers.get('Authorization')).toBe('Bearer renewed-jwt');
    expect(retriedParts.request.headers.get('Authorization')).toBe('Bearer renewed-jwt');
    retriedJobs.flush({ items: ['job1'] });
    retriedParts.flush(['part1']);

    expect(result1).toEqual({ items: ['job1'] });
    expect(result2).toEqual(['part1']);

    // Retry at most once: if a retried request still returns 401, do not loop back to /api/auth/refresh
    const errorSpy = vi.spyOn(notifications, 'error');
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    http.get('/api/auth/me').subscribe({
      error: () => {
        // expected
      },
    });
    httpMock
      .expectOne('/api/auth/me')
      .flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'still-rejected-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    httpMock
      .expectOne('/api/auth/me')
      .flush({ message: 'Still rejected' }, { status: 401, statusText: 'Unauthorized' });
    httpMock.expectNone('/api/auth/refresh');
    expect(authService.isAuthenticated()).toBe(false);
    expect(navSpy).toHaveBeenCalledWith('/staff-signin');
    expect(errorSpy).toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('recovers missing CSRF token on 403 refresh and keeps session intact when logout fails', () => {
    const errorSpy = vi.spyOn(notifications, 'error');
    const infoSpy = vi.spyOn(notifications, 'info');
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    // 403 on /auth/refresh triggers GET /api/auth/csrf and retries refresh once
    let restoredRole: string | undefined;
    authService.refreshAccessToken(true).subscribe((session) => {
      restoredRole = session?.role;
    });
    httpMock
      .expectOne('/api/auth/refresh')
      .flush({ message: 'Missing CSRF' }, { status: 403, statusText: 'Forbidden' });
    httpMock.expectOne('/api/auth/csrf').flush(null);
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'recovered-jwt',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    expect(restoredRole).toBe('CUSTOMER');
    expect(authService.isAuthenticated()).toBe(true);

    // Failed /auth/logout must NOT clear session, notify success, or redirect
    let logoutFailed = false;
    authService.logout(true).subscribe({
      error: () => {
        logoutFailed = true;
      },
    });
    httpMock
      .expectOne('/api/auth/logout')
      .flush({ message: 'CSRF verification failed' }, { status: 403, statusText: 'Forbidden' });
    expect(logoutFailed).toBe(true);
    expect(authService.isAuthenticated()).toBe(true);
    expect(infoSpy).not.toHaveBeenCalled();
    expect(errorSpy).toHaveBeenCalledWith('CSRF verification failed');
    expect(navSpy).not.toHaveBeenCalled();

    // Confirmed /auth/logout clears session, notifies success, and redirects
    authService.logout(true).subscribe();
    httpMock.expectOne('/api/auth/logout').flush(null);
    expect(authService.isAuthenticated()).toBe(false);
    expect(infoSpy).toHaveBeenCalledWith('Signed out of TechVisit.');
    expect(navSpy).toHaveBeenCalledWith('/staff-signin');
  });
});
