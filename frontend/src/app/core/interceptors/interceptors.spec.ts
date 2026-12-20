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
        provideHttpClient(withInterceptors([loadingInterceptor, authInterceptor, errorInterceptor])),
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

    // 401 on protected endpoint clears session and redirects
    http.get('/api/job-cards').subscribe({
      error: () => {
        // expected
      },
    });
    httpMock
      .expectOne('/api/job-cards')
      .flush({ message: 'Expired token' }, { status: 401, statusText: 'Unauthorized' });
    expect(authService.isAuthenticated()).toBe(false);
    expect(navSpy).toHaveBeenCalledWith('/staff-signin');
  });
});
