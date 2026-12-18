import { BreakpointObserver } from '@angular/cdk/layout';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MatSidenav } from '@angular/material/sidenav';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { App } from './app';
import { routes } from './app.routes';
import { AuthService, LoadingService } from './core/services';

describe('App Shell', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
  });

  it('renders TechVisit branding in guest mode without staff controls', async () => {
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.querySelector('.tv-brand')?.textContent).toContain('TechVisit');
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
    expect(compiled.querySelector('.tv-global-progress')).not.toBeNull();

    const logoutBtn = compiled.querySelector('.tv-logout-btn') as HTMLButtonElement;
    logoutBtn.click();
    loadingService.stop();
    fixture.detectChanges();

    expect(authService.isAuthenticated()).toBe(false);
    expect(compiled.querySelector('.tv-staff-badge')).toBeNull();
    expect(compiled.querySelector('.tv-global-progress')).toBeNull();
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

    const sidenav = fixture.debugElement.query(By.directive(MatSidenav)).componentInstance as MatSidenav;
    const menuBtn = (fixture.nativeElement as HTMLElement).querySelector('.tv-menu-btn') as HTMLButtonElement;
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
