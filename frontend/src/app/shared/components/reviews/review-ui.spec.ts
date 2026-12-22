import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../core/services';
import { ReviewEditorComponent } from './review-editor.component';
import { ReviewFeedComponent } from './review-feed.component';

describe('Reviews', () => {
  let http: HttpTestingController;
  let authService: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ReviewFeedComponent, ReviewEditorComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
  });
  afterEach(() => http.verify());

  it('shows read-only reviews without like or dislike buttons for signed-out guests', () => {
    const fixture = TestBed.createComponent(ReviewFeedComponent);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('article')).toBeNull();
    http.expectOne('/api/public/reviews').flush([
      {
        id: 7,
        rating: 4,
        comment: 'The display is working again.',
        deviceType: 'MOBILE',
        customerName: 'Customer1',
        helpfulCount: 3,
        notHelpfulCount: 1,
        myVote: null,
        updatedAt: '2026-12-20T08:00:00Z',
      },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('4.0 · Delightful');
    expect(el.textContent).toContain('The display is working again.');
    expect(el.textContent).toContain('Customer1');
    expect(el.textContent).toContain('3 found helpful');
    expect(el.textContent).toContain('Sign in to like or dislike reviews.');
    expect(el.querySelectorAll('article').length).toBe(1);
    expect(el.querySelectorAll('article img').length).toBe(0);
    expect(el.querySelector('[data-testid="review-helpful-btn"]')).toBeNull();
    expect(el.querySelector('[data-testid="review-not-helpful-btn"]')).toBeNull();
  });

  it('allows logged-in users to like or dislike reviews and blocks rapid double clicks', () => {
    authService.login({ email: 'customer1@example.test', password: 'secret' }).subscribe();
    http.expectOne('/api/auth/login').flush({
      token: 'jwt-cust-1',
      email: 'customer1@example.test',
      fullName: 'Customer1',
      role: 'CUSTOMER',
    });

    const fixture = TestBed.createComponent(ReviewFeedComponent);
    fixture.detectChanges();
    http.expectOne('/api/reviews').flush([
      {
        id: 7,
        rating: 4,
        comment: 'The display is working again.',
        deviceType: 'MOBILE',
        customerName: 'Customer1',
        helpfulCount: 3,
        notHelpfulCount: 1,
        myVote: null,
        updatedAt: '2026-12-20T08:00:00Z',
      },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const helpfulBtn = el.querySelector<HTMLButtonElement>('[data-testid="review-helpful-btn"]')!;
    expect(helpfulBtn).not.toBeNull();
    helpfulBtn.click();
    helpfulBtn.click(); // In-flight second click must be ignored
    const voteReq = http.expectOne('/api/reviews/7/vote');
    expect(voteReq.request.method).toBe('POST');
    expect(voteReq.request.body).toEqual({ helpful: true });
    voteReq.flush({
      id: 7,
      rating: 4,
      comment: 'The display is working again.',
      deviceType: 'MOBILE',
      customerName: 'Customer1',
      helpfulCount: 4,
      notHelpfulCount: 1,
      myVote: 'HELPFUL',
      updatedAt: '2026-12-20T08:00:00Z',
    });
    fixture.detectChanges();
    expect(el.textContent).toContain('Helpful for 4');
    expect(helpfulBtn.getAttribute('aria-pressed')).toBe('true');
  });

  it('always submits written reviews publicly and preserves edit version', async () => {
    const fixture = TestBed.createComponent(ReviewEditorComponent);
    fixture.componentRef.setInput('job', {
      jobNumber: 'TV-2026-0001',
      deviceBrandModel: 'Phone',
      technician: { displayName: 'Taylor' },
      review: { rating: 3, comment: 'Okay', version: 2, shareComment: true, hidden: false },
    });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const dialog = el.querySelector('dialog')!;
    dialog.showModal = vi.fn();
    dialog.close = vi.fn();
    el.querySelector<HTMLButtonElement>('.prompt button')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('[data-testid="review-visibility-notice"]')?.textContent).toContain(
      'Your name, rating, and written feedback appear publicly',
    );
    el.querySelectorAll<HTMLInputElement>('input[type=radio]')[4].click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[type=submit]')!.click();
    const req = http.expectOne('/api/customer/bookings/TV-2026-0001/review');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      rating: 5,
      comment: 'Okay',
      version: 2,
      shareComment: true,
    });
    req.flush({ version: 3 });
    expect(dialog.close).toHaveBeenCalled();
  });
});
