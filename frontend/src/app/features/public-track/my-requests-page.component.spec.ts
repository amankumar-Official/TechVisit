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
    expect(compiled.textContent).toContain('Awaiting technician');
    expect(compiled.textContent).toContain('Runs only on charger');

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
});
