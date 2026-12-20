import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { readSelection } from '../../core/models/repair-selection';
import { convertToParamMap, provideRouter } from '@angular/router';
import { AuthService } from '../../core/services';
import { HomePageComponent } from './home-page.component';

describe('HomePageComponent', () => {
  let httpMock: HttpTestingController;
  let authService: AuthService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HomePageComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
  });

  afterEach(() => {
    for (const req of httpMock.match(
      (r) => r.url === '/api/public/reviews' || r.url === '/api/reviews',
    )) {
      if (!req.cancelled) req.flush([]);
    }
    httpMock.verify();
  });

  it('shows customer, technician, and tracking entry points when signed out', async () => {
    const fixture = TestBed.createComponent(HomePageComponent);
    fixture.detectChanges();
    await fixture.whenStable();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('at your doorstep.');
    expect(el.textContent).toContain('Mobile phone');
    expect(el.textContent).toContain('Frequently asked');
    expect(el.querySelector('[data-testid="home-login-btn"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="home-start-btn"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="home-track-btn"]')).not.toBeNull();
    expect(el.querySelector('#devices')).not.toBeNull();
    expect(el.querySelector('#process')).not.toBeNull();
    expect(el.querySelector('img.tv-hero-img')?.getAttribute('src')).toBe(
      '/images/hero-repair.jpg',
    );
    expect(el.querySelectorAll('.steps article').length).toBe(3);
    expect(el.querySelector('footer.tv-footer')).not.toBeNull();
  });

  it('shows role-appropriate CTAs when signed in as CUSTOMER, TECHNICIAN, or ADMIN', async () => {
    const fixture = TestBed.createComponent(HomePageComponent);
    const el = fixture.nativeElement as HTMLElement;

    authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-jwt',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(el.textContent).toContain('Welcome back, Ananya Sharma');
    expect(el.querySelector('[data-testid="home-book-btn"]')?.getAttribute('href')).toBe('/book');
    expect(el.querySelector('[data-testid="home-my-requests-btn"]')?.getAttribute('href')).toBe(
      '/my-requests',
    );

    authService.login({ email: 'rohan@techvisit.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'rohan@techvisit.test',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(el.textContent).toContain('Welcome back, Rohan Verma');
    expect(el.querySelector('[data-testid="home-workbench-btn"]')?.getAttribute('href')).toBe(
      '/workbench',
    );

    authService.login({ email: 'admin@techvisit.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'admin-jwt',
      email: 'admin@techvisit.test',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    fixture.detectChanges();
    await fixture.whenStable();

    expect(el.textContent).toContain('Welcome back, Asha Menon');
    expect(el.querySelector('[data-testid="home-dashboard-btn"]')?.getAttribute('href')).toBe(
      '/dashboard',
    );
    expect(el.querySelector('[data-testid="home-inventory-btn"]')?.getAttribute('href')).toBe(
      '/inventory',
    );
  });
});

describe('Repair selections', () => {
  it('keeps only valid categories for the chosen device and removes duplicates', () => {
    const result = readSelection(
      convertToParamMap({
        device: 'MOBILE',
        issue: ['DISPLAY_SCREEN', 'DISPLAY_SCREEN', 'POWER_BATTERY', 'THERMAL_COOLING', 'unknown'],
      }),
    );
    expect(result?.issues).toEqual(['DISPLAY_SCREEN', 'POWER_BATTERY']);
    expect(readSelection(convertToParamMap({ device: 'unknown' }))).toBeNull();
  });
});
