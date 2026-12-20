import { BreakpointObserver } from '@angular/cdk/layout';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MatSidenav } from '@angular/material/sidenav';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { App } from './app';
import { routes } from './app.routes';
import { roleGuard } from './core/guards';
import { AuthService, LoadingService, NAV_LINKS, SHELL_ROUTES } from './core/services';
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

  it('renders clean TechVisit header in guest mode without Home button or staff controls', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.querySelector('.tv-brand')?.textContent).toContain('TechVisit');
    expect(compiled.querySelector('.tv-header-actions')?.textContent).toContain('Track Repair');
    expect(compiled.querySelector('.tv-header-actions')?.textContent).toContain('Sign In');
    expect(compiled.querySelector('.tv-toolbar nav')?.textContent).not.toContain('Home');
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

    const logoutBtn = compiled.querySelector('.tv-logout-btn') as HTMLButtonElement;
    logoutBtn.click();
    loadingService.stop();
    fixture.detectChanges();

    expect(authService.isAuthenticated()).toBe(false);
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
      ],
    }).compileComponents();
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
