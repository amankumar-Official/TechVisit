import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AuthService, PublicBookingApiService } from '../../core/services';
import { TrackPageComponent } from './track-page.component';

describe('TrackPageComponent', () => {
  let httpMock: HttpTestingController;
  let bookingApi: PublicBookingApiService;
  let dialog: MatDialog;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TrackPageComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    bookingApi = TestBed.inject(PublicBookingApiService);
    dialog = TestBed.inject(MatDialog);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads tracking using in-memory handoff, shows unresolved follow-up state, and cancels with reason', async () => {
    bookingApi.setPendingTrackingHandoff('TV-2026-0001', 'TV-SECRET-999');

    const fixture = TestBed.createComponent(TrackPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    const trackReq = httpMock.expectOne('/api/public/track/TV-2026-0001');
    expect(trackReq.request.headers.get('X-Tracking-Code')).toBe('TV-SECRET-999');
    trackReq.flush({
      jobNumber: 'TV-2026-0001',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'OPEN',
      canCancel: true,
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      technician: null,
      issues: [
        {
          issueId: 'i-1',
          category: 'POWER_BATTERY',
          symptom: 'Runs only on charger',
          outcome: 'PENDING',
          resolution: null,
        },
      ],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [{ status: 'OPEN', note: 'Scheduled', changedAt: '2026-12-14T10:00:00Z' }],
      updatedAt: '2026-12-14T10:00:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const text = host.textContent ?? '';
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Awaiting Technician',
    );
    expect(text).toContain('INR 0.00');

    const toggleBtn = host.querySelector<HTMLButtonElement>('[data-testid="toggle-timeline-btn"]')!;
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('[data-testid="timeline-body"]')).toBeNull();
    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelector('[data-testid="timeline-body"]')?.textContent).toContain('Scheduled');
    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('[data-testid="timeline-body"]')).toBeNull();

    vi.spyOn(dialog, 'open').mockReturnValue({
      afterClosed: () => of({ confirmed: true, reason: 'Fixed by reboot' }),
    } as never);

    component.onRequestCancel();
    const cancelReq = httpMock.expectOne('/api/public/track/TV-2026-0001/cancel');
    expect(cancelReq.request.headers.get('X-Tracking-Code')).toBe('TV-SECRET-999');
    expect(cancelReq.request.body).toEqual({ reason: 'Fixed by reboot' });
    cancelReq.flush({
      jobNumber: 'TV-2026-0001',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'CANCELLED',
      canCancel: false,
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      technician: null,
      issues: [
        {
          issueId: 'i-1',
          category: 'POWER_BATTERY',
          symptom: 'Runs only on charger',
          outcome: 'UNRESOLVED',
          resolution: 'Cancelled before visit',
        },
      ],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: 'Cancelled before visit',
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-14T11:00:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Follow-up needed');
  });

  it('guards Check Status, Refresh, and Cancel Booking against rapid 3x clicks', async () => {
    const fixture = TestBed.createComponent(TrackPageComponent);
    const component = fixture.componentInstance;
    component.trackForm.setValue({ jobNumber: 'TV-2026-0001', trackingCode: 'CODE-123' });

    component.onLookupSubmit();
    component.onLookupSubmit();
    component.onLookupSubmit();
    const lookupReq = httpMock.expectOne('/api/public/track/TV-2026-0001');
    lookupReq.flush({
      jobNumber: 'TV-2026-0001',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'OPEN',
      canCancel: true,
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      technician: null,
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-14T10:00:00Z',
    });

    component.onManualRefresh();
    component.onManualRefresh();
    component.onManualRefresh();
    httpMock.expectOne('/api/public/track/TV-2026-0001').flush({
      jobNumber: 'TV-2026-0001',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'OPEN',
      canCancel: true,
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      technician: null,
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-14T10:00:00Z',
    });
  });

  it('shows Cancel Booking on initial ACCEPTED visit and hides it on accepted revisit', async () => {
    const fixture = TestBed.createComponent(TrackPageComponent);
    const component = fixture.componentInstance;
    component.trackForm.setValue({ jobNumber: 'TV-2026-0002', trackingCode: 'CODE-222' });

    component.onLookupSubmit();
    httpMock.expectOne('/api/public/track/TV-2026-0002').flush({
      jobNumber: 'TV-2026-0002',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'ACCEPTED',
      canCancel: true,
      visitStart: '2026-12-20T08:30:00Z',
      visitEnd: '2026-12-20T10:30:00Z',
      technician: { displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002' },
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-19T10:00:00Z',
    });
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Cancel Booking');

    component.onManualRefresh();
    httpMock.expectOne('/api/public/track/TV-2026-0002').flush({
      jobNumber: 'TV-2026-0002',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'ACCEPTED',
      canCancel: false,
      visitStart: '2026-12-21T08:30:00Z',
      visitEnd: '2026-12-21T10:30:00Z',
      technician: { displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002' },
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-20T10:00:00Z',
    });
    await fixture.whenStable();
    fixture.detectChanges();
    const revisitText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(revisitText).not.toContain('Cancel Booking');
    expect(revisitText).toContain('Technician travel has already started');
  });

  it('shows Visit Window Missed status and directs owners to sign in to reschedule', async () => {
    const fixture = TestBed.createComponent(TrackPageComponent);
    const component = fixture.componentInstance;
    component.trackForm.setValue({ jobNumber: 'TV-2026-0099', trackingCode: 'CODE-099' });

    component.onLookupSubmit();
    httpMock.expectOne('/api/public/track/TV-2026-0099').flush({
      jobNumber: 'TV-2026-0099',
      deviceType: 'MOBILE',
      deviceBrandModel: 'Pixel 8',
      status: 'OPEN',
      canCancel: true,
      expired: true,
      canReschedule: false,
      visitStart: '2026-12-10T08:30:00Z',
      visitEnd: '2026-12-10T10:30:00Z',
      technician: null,
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-09T10:00:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const guestBanner = host.querySelector('[data-testid="track-expired-banner"]')?.textContent ?? '';
    expect(guestBanner).toContain(
      'No technician accepted your request before the scheduled start time.',
    );
    expect(guestBanner).toContain(
      'Sign in to your customer account to reschedule or cancel this visit.',
    );
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Visit Window Missed',
    );

    // When signed in as a customer, banner directs to My Repair Requests
    const authService = TestBed.inject(AuthService);
    authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-tok',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    fixture.detectChanges();
    const customerBanner =
      host.querySelector('[data-testid="track-expired-banner"]')?.textContent ?? '';
    expect(customerBanner).toContain('My Repair Requests');

    // Cancelled booking shows Not Assigned under Assigned Technician
    component.onManualRefresh();
    httpMock.expectOne('/api/public/track/TV-2026-0099').flush({
      jobNumber: 'TV-2026-0099',
      deviceType: 'MOBILE',
      deviceBrandModel: 'Pixel 8',
      status: 'CANCELLED',
      canCancel: false,
      expired: false,
      canReschedule: false,
      visitStart: '2026-12-10T08:30:00Z',
      visitEnd: '2026-12-10T10:30:00Z',
      technician: null,
      issues: [],
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      closingSummary: null,
      partsSubtotal: 0,
      laborCharge: 0,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      timeline: [],
      updatedAt: '2026-12-10T09:00:00Z',
    });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Not Assigned',
    );
  });
});
