import { ViewportScroller } from '@angular/common';
import { BreakpointObserver } from '@angular/cdk/layout';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MatDialog } from '@angular/material/dialog';
import { MatSidenav } from '@angular/material/sidenav';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { App } from './app';
import { routes } from './app.routes';
import { roleGuard } from './core/guards';
import {
  AUTH_BROADCAST_CHANNEL,
  AuthService,
  LoadingService,
  NAV_LINKS,
  NotificationService,
  SHELL_ROUTES,
} from './core/services';
import { HomePageComponent } from './features/home/home-page.component';

@Component({
  standalone: true,
  template: '<p>Sub Page</p>',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class StubRouteComponent {}

describe('App Shell', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: SHELL_ROUTES,
          useValue: {
            homeRoute: '/',
            loginRoute: '/login',
            customerDefaultRoute: '/my-requests',
            adminDefaultRoute: '/dashboard',
            technicianDefaultRoute: '/workbench',
          },
        },
        {
          provide: NAV_LINKS,
          useValue: [
            {
              label: 'Track Repair',
              route: '/track',
              icon: 'track_changes',
              visibility: 'GUEST_ONLY',
            },
            {
              label: 'Sign In / Register',
              route: '/login',
              icon: 'login',
              visibility: 'GUEST_ONLY',
            },
          ],
        },
      ],
    }).compileComponents();
  });

  it('renders Home before Services in guest navigation, routes Home cleanly to / and scrolls to top, without staff controls', async () => {
    const router = TestBed.inject(Router);
    const scroller = TestBed.inject(ViewportScroller);
    const scrollSpy = vi.spyOn(scroller, 'scrollToPosition');

    router.resetConfig([
      { path: '', pathMatch: 'full', component: HomePageComponent },
      { path: 'track', component: StubRouteComponent },
    ]);

    const fixture = TestBed.createComponent(App);
    await router.navigateByUrl('/track');
    fixture.detectChanges();
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.querySelector('.tv-brand')?.textContent).toContain('TechVisit');
    expect(compiled.querySelector('.tv-header-actions')?.textContent).toContain('Track Repair');
    expect(compiled.querySelector('.tv-header-actions')?.textContent).toContain('Sign In');

    const sectionLinks = Array.from(compiled.querySelectorAll('.tv-sections a')).map((a) =>
      a.textContent?.trim(),
    );
    expect(sectionLinks).toEqual(['Home', 'Services', 'How it works', 'FAQs']);

    const homeLink = compiled.querySelector('.tv-sections a') as HTMLAnchorElement;
    homeLink.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect(scrollSpy).toHaveBeenCalledWith([0, 0]);

    expect(compiled.querySelector('.tv-staff-badge')).toBeNull();
    expect(compiled.querySelector('.tv-logout-btn')).toBeNull();
  });

  it('displays staff badge, logout button, and global loading progress bar when active', async () => {
    const authService = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const loadingService = TestBed.inject(LoadingService);

    authService.login({ email: 'tech1@techvisit.com', password: 'secret' }).subscribe();
    const loginReq = httpMock.expectOne('/api/auth/login');
    loginReq.flush({
      token: 'jwt-token-in-memory',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    loadingService.start();
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.tv-staff-role')?.textContent?.trim()).toBe('TECHNICIAN');
    expect(compiled.querySelector('.tv-staff-name')?.textContent?.trim()).toBe('Rohan Verma');
    expect(compiled.querySelector('.tv-header-actions')).toBeNull();
    expect(compiled.querySelector('.tv-global-progress')).not.toBeNull();

    const notifications = TestBed.inject(NotificationService);
    const infoSpy = vi.spyOn(notifications, 'info');
    const errSpy = vi.spyOn(notifications, 'error');

    // Failed backend logout keeps session active, surfaces error, and never shows success toast
    const logoutBtn = compiled.querySelector('.tv-logout-btn') as HTMLButtonElement;
    logoutBtn.click();
    fixture.detectChanges();
    expect(logoutBtn.disabled).toBe(true);
    httpMock
      .expectOne('/api/auth/logout')
      .flush({ message: 'CSRF validation failed' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();

    expect(authService.isAuthenticated()).toBe(true);
    expect(logoutBtn.disabled).toBe(false);
    expect(errSpy).toHaveBeenCalledWith('CSRF validation failed');
    expect(infoSpy).not.toHaveBeenCalled();

    // Confirmed server logout clears session, stops loader once done, and notifies success
    logoutBtn.click();
    httpMock.expectOne('/api/auth/logout').flush(null);
    loadingService.stop();
    fixture.detectChanges();

    expect(authService.isAuthenticated()).toBe(false);
    expect(infoSpy).toHaveBeenCalledWith('Signed out of TechVisit.');
    expect(compiled.querySelector('.tv-staff-badge')).toBeNull();
    expect(compiled.querySelector('.tv-header-actions')).not.toBeNull();
    expect(compiled.querySelector('.tv-global-progress')).toBeNull();
    for (const req of httpMock.match(
      (r) => r.url === '/api/public/reviews' || r.url === '/api/reviews',
    )) {
      if (!req.cancelled) req.flush([]);
    }
    httpMock.verify();
  });

  it('routes clicking TechVisit brand link in navbar to the shared Home page across roles', async () => {
    const authService = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    router.resetConfig([
      { path: '', pathMatch: 'full', component: HomePageComponent },
      { path: 'track', component: StubRouteComponent },
      { path: 'workbench', canActivate: [roleGuard('TECHNICIAN')], component: StubRouteComponent },
      { path: 'book', canActivate: [roleGuard('CUSTOMER')], component: StubRouteComponent },
      { path: 'dashboard', canActivate: [roleGuard('ADMIN')], component: StubRouteComponent },
    ]);

    const fixture = TestBed.createComponent(App);
    await router.navigateByUrl('/track');
    fixture.detectChanges();
    await fixture.whenStable();

    const brandLink = (fixture.nativeElement as HTMLElement).querySelector(
      '.tv-brand',
    ) as HTMLAnchorElement;
    expect(brandLink.getAttribute('href')).toBe('/');

    brandLink.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('at your doorstep.');

    authService.login({ email: 'tech1@techvisit.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-tok',
      email: 'tech1@techvisit.test',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    await router.navigateByUrl('/workbench');
    fixture.detectChanges();
    await fixture.whenStable();

    brandLink.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Welcome back, Rohan Verma',
    );

    authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-tok',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    await router.navigateByUrl('/book');
    fixture.detectChanges();
    await fixture.whenStable();

    brandLink.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Welcome back, Ananya Sharma',
    );

    authService.login({ email: 'admin@techvisit.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'admin-tok',
      email: 'admin@techvisit.test',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    await router.navigateByUrl('/dashboard');
    fixture.detectChanges();
    await fixture.whenStable();

    brandLink.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Welcome back, Asha Menon',
    );
    for (const req of httpMock.match(
      (r) => r.url === '/api/public/reviews' || r.url === '/api/reviews',
    )) {
      if (!req.cancelled) req.flush([]);
    }
    httpMock.verify();
  });

  it('restores customer, technician, and admin deep links after refresh without sign-in flicker and lets guests access public pages', async () => {
    const authService = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    router.resetConfig([
      { path: '', pathMatch: 'full', component: HomePageComponent },
      { path: 'login', component: StubRouteComponent },
      { path: 'track', component: StubRouteComponent },
      { path: 'my-requests', canActivate: [roleGuard('CUSTOMER')], component: StubRouteComponent },
      { path: 'workbench', canActivate: [roleGuard('TECHNICIAN')], component: StubRouteComponent },
      { path: 'dashboard', canActivate: [roleGuard('ADMIN')], component: StubRouteComponent },
      {
        path: 'job-cards/:id',
        canActivate: [roleGuard('ADMIN', 'TECHNICIAN')],
        component: StubRouteComponent,
      },
    ]);

    const fixture = TestBed.createComponent(App);

    // 1. Valid session restores deep URL across roles (e.g. /job-cards/42 for TECHNICIAN)
    const restoreTech = authService.restoreSession();
    const navPromise = router.navigateByUrl('/job-cards/42');
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('[data-testid="session-restoring-indicator"]')).not.toBeNull();
    expect(compiled.querySelector('.tv-nav-cta')).toBeNull();

    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'restored-tech',
      email: 'tech1@techvisit.test',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    await restoreTech;
    await navPromise;
    fixture.detectChanges();

    expect(router.url).toBe('/job-cards/42');
    expect(compiled.querySelector('.tv-staff-role')?.textContent?.trim()).toBe('TECHNICIAN');

    // 2. Customer and Admin sessions preserve /my-requests and /dashboard across refreshes
    authService.clearSession();
    const restoreCust = authService.restoreSession();
    const custNav = router.navigateByUrl('/my-requests');
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'restored-cust',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    await restoreCust;
    await custNav;
    fixture.detectChanges();
    expect(router.url).toBe('/my-requests');

    authService.clearSession();
    const restoreAdmin = authService.restoreSession();
    const adminNav = router.navigateByUrl('/dashboard');
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'restored-admin',
      email: 'admin@techvisit.test',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    await restoreAdmin;
    await adminNav;
    fixture.detectChanges();
    expect(router.url).toBe('/dashboard');

    // 3. Guest refresh failing allows access to public /track page without redirect
    authService.clearSession();
    const restoreGuest = authService.restoreSession();
    const publicNav = router.navigateByUrl('/track');
    httpMock
      .expectOne('/api/auth/refresh')
      .flush({ message: 'No cookie' }, { status: 401, statusText: 'Unauthorized' });
    await restoreGuest;
    await publicNav;
    fixture.detectChanges();
    expect(router.url).toBe('/track');
    expect(authService.isAuthenticated()).toBe(false);
    httpMock.verify();
  });
});

describe('App Shell (Mobile Viewport)', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: BreakpointObserver,
          useValue: { observe: () => of({ matches: true, breakpoints: {} }) },
        },
        {
          provide: SHELL_ROUTES,
          useValue: {
            homeRoute: '/',
            loginRoute: '/login',
            customerDefaultRoute: '/my-requests',
            adminDefaultRoute: '/dashboard',
            technicianDefaultRoute: '/workbench',
          },
        },
      ],
    }).compileComponents();
  });

  it('clears session, closes open drawer and dialogs, and redirects to /login on cross-tab LOGOUT broadcast without calling /api/auth/logout', async () => {
    const authService = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    const dialog = TestBed.inject(MatDialog);
    const closeAllSpy = vi.spyOn(dialog, 'closeAll');

    router.resetConfig([
      { path: '', pathMatch: 'full', component: StubRouteComponent },
      { path: 'login', component: StubRouteComponent },
      { path: 'my-requests', canActivate: [roleGuard('CUSTOMER')], component: StubRouteComponent },
    ]);

    const fixture = TestBed.createComponent(App);
    authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-tok',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });

    await router.navigateByUrl('/my-requests');
    fixture.detectChanges();
    await fixture.whenStable();

    const sidenav = fixture.debugElement.query(By.directive(MatSidenav))
      .componentInstance as MatSidenav;
    const menuBtn = (fixture.nativeElement as HTMLElement).querySelector(
      '.tv-menu-btn',
    ) as HTMLButtonElement;
    menuBtn.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(sidenav.opened).toBe(true);

    // Simulate receiving a LOGOUT broadcast event from another tab on BroadcastChannel
    const channel = (
      authService as unknown as {
        authChannel: { onmessage: ((ev: MessageEvent) => void) | null } | null;
      }
    ).authChannel;
    expect(AUTH_BROADCAST_CHANNEL).toBe('techvisit-auth-channel');
    expect(channel?.onmessage).toBeTypeOf('function');

    channel?.onmessage?.(
      new MessageEvent('message', {
        data: { type: 'LOGOUT', senderId: 'other-tab-id', timestamp: Date.now() },
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(authService.isAuthenticated()).toBe(false);
    expect(sidenav.opened).toBe(false);
    expect(closeAllSpy).toHaveBeenCalledTimes(1);
    expect(router.url).toBe('/login');
    expect((fixture.nativeElement as HTMLElement).querySelector('.tv-staff-badge')).toBeNull();
    httpMock.expectNone('/api/auth/logout');
    httpMock.verify();
  });

  it('opens and closes the mobile navigation drawer when clicking the menu toggle button', async () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();

    const sidenav = fixture.debugElement.query(By.directive(MatSidenav))
      .componentInstance as MatSidenav;
    const menuBtn = (fixture.nativeElement as HTMLElement).querySelector(
      '.tv-menu-btn',
    ) as HTMLButtonElement;
    expect(menuBtn).not.toBeNull();
    expect(sidenav.opened).toBe(false);

    menuBtn.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(sidenav.opened).toBe(true);
    expect(menuBtn.getAttribute('aria-expanded')).toBe('true');

    menuBtn.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(sidenav.opened).toBe(false);
    expect(menuBtn.getAttribute('aria-expanded')).toBe('false');
  });
});
