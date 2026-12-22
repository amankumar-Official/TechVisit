import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { MyRequestsPageComponent } from './my-requests-page.component';

describe('MyRequestsPageComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MyRequestsPageComponent],
      providers: [
        provideRouter([{ path: 'book', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads signed-in customer requests, renders outcomes & costs, and supports pre-departure cancellation', async () => {
    const dialog = TestBed.inject(MatDialog);
    vi.spyOn(dialog, 'open').mockReturnValue({
      afterClosed: () => of({ confirmed: true, reason: 'Plan changed' }),
    } as never);

    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/customer/bookings').flush([
      {
        jobNumber: 'TV-2026-0001',
        deviceType: 'LAPTOP',
        deviceBrandModel: 'ThinkPad X1',
        status: 'OPEN',
        canCancel: true,
        visitStart: '2026-12-16T08:30:00Z',
        visitEnd: '2026-12-16T10:30:00Z',
        technician: null,
        issues: [
          {
            issueId: 'iss-1',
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
        timeline: [
          {
            status: 'OPEN',
            note: 'Service visit scheduled for Indiranagar, Bengaluru.',
            changedAt: '2026-12-15T10:00:00Z',
          },
        ],
        updatedAt: '2026-12-15T10:00:00Z',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('TV-2026-0001');
    expect(compiled.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Awaiting Technician',
    );
    expect(compiled.textContent).toContain('Runs only on charger');

    const toggleBtn = compiled.querySelector<HTMLButtonElement>(
      '[data-testid="toggle-timeline-btn"]',
    )!;
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(compiled.querySelector('[data-testid="timeline-body"]')).toBeNull();
    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('true');
    expect(compiled.querySelector('[data-testid="timeline-body"]')?.textContent).toContain(
      'Service visit scheduled for Indiranagar, Bengaluru.',
    );
    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(compiled.querySelector('[data-testid="timeline-body"]')).toBeNull();

    component.onCancelSelected();
    const cancelReq = httpMock.expectOne('/api/customer/bookings/TV-2026-0001/cancel');
    expect(cancelReq.request.body).toEqual({ reason: 'Plan changed' });
    cancelReq.flush({
      jobNumber: 'TV-2026-0001',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      status: 'CANCELLED',
      canCancel: false,
      visitStart: '2026-12-16T08:30:00Z',
      visitEnd: '2026-12-16T10:30:00Z',
      technician: null,
      issues: [
        {
          issueId: 'iss-1',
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
      timeline: [],
      updatedAt: '2026-12-15T11:00:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Cancelled');
  });

  it('shows empty state CTA when customer has not placed any bookings yet', async () => {
    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/customer/bookings').flush([]);
    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('No Repair Requests Yet');
    expect(compiled.textContent).toContain('Book Home Repair');

    component.refreshNow();
    component.refreshNow();
    component.refreshNow();
    httpMock.expectOne('/api/customer/bookings').flush([]);
  });

  it('shows Cancel Booking for initial ACCEPTED booking and hides it for accepted revisit', async () => {
    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/customer/bookings').flush([
      {
        jobNumber: 'TV-2026-0010',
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
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Cancel Booking');

    component.refreshNow();
    httpMock.expectOne('/api/customer/bookings').flush([
      {
        jobNumber: 'TV-2026-0010',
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
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    const revisitText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(revisitText).not.toContain('Cancel Booking');
    expect(revisitText).toContain('Technician travel has already started');
  });

  it('displays tracking credentials, full bill breakdown, and completes payment when closed with balance due', async () => {
    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/customer/bookings').flush([
      {
        jobNumber: 'TV-2026-0099',
        trackingCode: 'TV-OWNER-CODE-99',
        deviceType: 'LAPTOP',
        deviceBrandModel: 'Dell XPS',
        status: 'COMPLETED',
        canCancel: false,
        visitStart: '2026-12-20T08:30:00Z',
        visitEnd: '2026-12-20T10:30:00Z',
        technician: { displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002' },
        issues: [],
        estimatedCost: 499,
        estimateApprovedAt: '2026-12-20T09:00:00Z',
        estimateDecision: 'APPROVED',
        closingSummary: 'Completed cleanly.',
        parts: [
          {
            partName: 'Battery Cell',
            sku: 'BAT-01',
            quantityUsed: 1,
            unitPriceAtUse: 100,
            lineTotal: 100,
          },
        ],
        partsSubtotal: 100,
        laborCharge: 49,
        subtotal: 149,
        taxPercent: 18,
        taxAmount: 26.82,
        totalCost: 175.82,
        advancePaid: 0,
        balanceDue: 175.82,
        timeline: [],
        updatedAt: '2026-12-20T10:00:00Z',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-testid="my-request-job-number"]')?.textContent?.trim()).toBe(
      'TV-2026-0099',
    );
    expect(el.querySelector('[data-testid="my-request-tracking-code"]')?.textContent?.trim()).toBe(
      'TV-OWNER-CODE-99',
    );
    expect(el.textContent).toContain('Battery Cell');
    expect(el.textContent).toContain('Tax (18%)');
    expect(el.textContent).toContain('Choose Payment Option');

    component.paymentForm.setValue({ paymentMethod: 'UPI', paymentReference: 'UPI-9988' });
    component.submitCustomerPayment();

    const payReq = httpMock.expectOne('/api/customer/bookings/TV-2026-0099/pay');
    expect(payReq.request.method).toBe('POST');
    expect(payReq.request.body).toEqual({ paymentMethod: 'UPI', paymentReference: 'UPI-9988' });
    payReq.flush({
      jobNumber: 'TV-2026-0099',
      trackingCode: 'TV-OWNER-CODE-99',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'Dell XPS',
      status: 'COMPLETED',
      canCancel: false,
      visitStart: '2026-12-20T08:30:00Z',
      visitEnd: '2026-12-20T10:30:00Z',
      technician: { displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002' },
      issues: [],
      estimatedCost: 499,
      estimateApprovedAt: '2026-12-20T09:00:00Z',
      estimateDecision: 'APPROVED',
      closingSummary: 'Completed cleanly.',
      parts: [],
      partsSubtotal: 100,
      laborCharge: 49,
      subtotal: 149,
      taxPercent: 18,
      taxAmount: 26.82,
      totalCost: 175.82,
      advancePaid: 175.82,
      balanceDue: 0,
      timeline: [{ status: 'COMPLETED', note: 'Paid via UPI', changedAt: '2026-12-20T10:05:00Z' }],
      updatedAt: '2026-12-20T10:05:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).toContain('Paid in Full');
    expect(el.textContent).not.toContain('Choose Payment Option');
  });

  it('displays Quote Approval OTP while ON_SITE and Work Completion OTP while IN_REPAIR', async () => {
    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    fixture.detectChanges();

    httpMock.expectOne('/api/customer/bookings').flush([
      {
        jobNumber: 'TV-2026-0102',
        trackingCode: 'TV-OWNER-CODE-102',
        quoteApprovalOtp: '482915',
        deviceType: 'LAPTOP',
        deviceBrandModel: 'HP Envy',
        status: 'ON_SITE',
        canCancel: false,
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
        updatedAt: '2026-12-20T09:00:00Z',
      },
      {
        jobNumber: 'TV-2026-0103',
        trackingCode: 'TV-OWNER-CODE-103',
        quoteApprovalOtp: '918273',
        deviceType: 'MOBILE',
        deviceBrandModel: 'Pixel 9',
        status: 'IN_REPAIR',
        canCancel: false,
        visitStart: '2026-12-20T08:30:00Z',
        visitEnd: '2026-12-20T10:30:00Z',
        technician: { displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002' },
        issues: [],
        estimatedCost: 1500,
        estimateApprovedAt: '2026-12-20T09:10:00Z',
        estimateDecision: 'APPROVED',
        closingSummary: null,
        partsSubtotal: 0,
        laborCharge: 0,
        taxAmount: 0,
        totalCost: 0,
        advancePaid: 0,
        balanceDue: 0,
        timeline: [],
        updatedAt: '2026-12-20T09:10:00Z',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Quote Approval OTP');
    expect(el.querySelector('[data-testid="customer-quote-otp"]')?.textContent?.trim()).toBe(
      '482915',
    );

    fixture.componentInstance.selectBooking('TV-2026-0103');
    fixture.detectChanges();
    expect(el.textContent).toContain('Work Completion OTP');
    expect(el.querySelector('[data-testid="customer-quote-otp"]')?.textContent?.trim()).toBe(
      '918273',
    );
  });

  it('shows Visit Window Missed notice, reschedules via dialog, refreshes bookings, and supports cancelling expired visits', async () => {
    const dialog = TestBed.inject(MatDialog);
    const expiredBooking = {
      jobNumber: 'TV-2026-0150',
      trackingCode: 'TV-OWNER-150',
      deviceType: 'LAPTOP' as const,
      deviceBrandModel: 'ThinkPad X1',
      status: 'OPEN' as const,
      canCancel: true,
      expired: true,
      canReschedule: true,
      visitStart: '2026-12-10T04:30:00Z',
      visitEnd: '2026-12-10T06:30:00Z',
      technician: null,
      issues: [
        {
          issueId: 'iss-1',
          category: 'POWER_BATTERY' as const,
          symptom: 'Battery drains quickly',
          outcome: 'PENDING' as const,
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
      timeline: [],
      updatedAt: '2026-12-09T10:00:00Z',
      version: 1,
    };
    const rescheduledBooking = {
      ...expiredBooking,
      expired: false,
      canReschedule: false,
      visitStart: '2026-12-25T08:30:00Z',
      visitEnd: '2026-12-25T10:30:00Z',
      version: 2,
    };

    const dialogSpy = vi.spyOn(dialog, 'open').mockReturnValue({
      afterClosed: () => of(rescheduledBooking),
    } as never);

    const fixture = TestBed.createComponent(MyRequestsPageComponent);
    fixture.detectChanges();
    httpMock.expectOne('/api/customer/bookings').flush([expiredBooking]);
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const bannerText = host.querySelector('[data-testid="expired-visit-banner"]')?.textContent ?? '';
    expect(bannerText).toContain('Visit Window Missed');
    expect(bannerText).toContain(
      'No technician accepted your request before the scheduled start time. Please choose another available slot or cancel your request.',
    );
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Visit Window Missed',
    );
    expect(host.querySelector('[data-testid="expired-cancel-btn"]')).not.toBeNull();

    host.querySelector<HTMLButtonElement>('[data-testid="reschedule-visit-btn"]')!.click();
    expect(dialogSpy).toHaveBeenCalled();

    // Silent background refresh triggers right after successful reschedule
    httpMock.expectOne('/api/customer/bookings').flush([rescheduledBooking]);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(host.querySelector('[data-testid="expired-visit-banner"]')).toBeNull();
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Awaiting Technician',
    );

    // Now test cancelling another expired visit and verify Assigned Technician becomes Not Assigned
    dialogSpy.mockReturnValue({
      afterClosed: () => of({ confirmed: true, reason: 'No longer needed' }),
    } as never);
    fixture.componentInstance.refreshNow();
    httpMock.expectOne('/api/customer/bookings').flush([expiredBooking]);
    await fixture.whenStable();
    fixture.detectChanges();

    host.querySelector<HTMLButtonElement>('[data-testid="expired-cancel-btn"]')!.click();
    const cancelReq = httpMock.expectOne('/api/customer/bookings/TV-2026-0150/cancel');
    expect(cancelReq.request.body).toEqual({ reason: 'No longer needed' });
    cancelReq.flush({ ...expiredBooking, status: 'CANCELLED', canCancel: false, expired: false });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.textContent).toContain('Cancelled');
    expect(host.querySelector('[data-testid="assigned-technician-text"]')?.textContent?.trim()).toBe(
      'Not Assigned',
    );
  });
});
