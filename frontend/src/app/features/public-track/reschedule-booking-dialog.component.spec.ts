import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { RescheduleBookingDialogComponent } from './reschedule-booking-dialog.component';

describe('RescheduleBookingDialogComponent', () => {
  let httpMock: HttpTestingController;
  let closeSpy: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    closeSpy = vi.fn();
    await TestBed.configureTestingModule({
      imports: [RescheduleBookingDialogComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: MAT_DIALOG_DATA,
          useValue: {
            jobNumber: 'TV-2026-0088',
            deviceBrandModel: 'Dell XPS 13',
            visitStart: '2026-12-20T04:30:00Z',
            visitEnd: '2026-12-20T06:30:00Z',
            version: 2,
          },
        },
        {
          provide: MatDialogRef,
          useValue: { close: closeSpy },
        },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads available slots on date change, shows validation/conflict errors, and submits reschedule cleanly', async () => {
    const fixture = TestBed.createComponent(RescheduleBookingDialogComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    const initialDate = component.form.controls.visitDate.value;
    httpMock.expectOne(`/api/public/slots?date=${initialDate}`).flush([
      {
        visitStart: `${initialDate}T08:30:00Z`,
        visitEnd: `${initialDate}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Missed Appointment Window');
    expect(host.textContent).toContain('Dell XPS 13');
    expect(component.form.controls.visitStart.value).toBe(`${initialDate}T08:30:00Z`);

    // Move to next day with 0 slots -> Confirm button stays disabled cleanly
    component.checkNextDay();
    const emptyDate = component.form.controls.visitDate.value;
    httpMock.expectOne(`/api/public/slots?date=${emptyDate}`).flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.textContent).toContain('No visit windows remain on this date');
    const confirmBtn = host.querySelector<HTMLButtonElement>(
      '[data-testid="confirm-reschedule-btn"]',
    )!;
    expect(confirmBtn.disabled).toBe(true);

    // Move to a future date with open slot, trigger 409 conflict, then succeed on second attempt
    component.checkNextDay();
    const nextDate = component.form.controls.visitDate.value;
    const chosenSlot = `${nextDate}T10:30:00Z`;
    httpMock.expectOne(`/api/public/slots?date=${nextDate}`).flush([
      {
        visitStart: chosenSlot,
        visitEnd: `${nextDate}T12:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(confirmBtn.disabled).toBe(false);

    confirmBtn.click();
    const conflictReq = httpMock.expectOne('/api/customer/bookings/TV-2026-0088/reschedule');
    expect(conflictReq.request.body).toEqual({ visitStart: chosenSlot, version: 2 });
    conflictReq.flush(
      { message: 'Selected visit window has reached capacity.' },
      { status: 409, statusText: 'Conflict' },
    );
    // Dialog refreshes slots after failure without closing
    httpMock.expectOne(`/api/public/slots?date=${nextDate}`).flush([
      {
        visitStart: chosenSlot,
        visitEnd: `${nextDate}T12:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="reschedule-error"]')?.textContent).toContain(
      'Selected visit window has reached capacity.',
    );
    expect(closeSpy).not.toHaveBeenCalled();

    confirmBtn.click();
    const okReq = httpMock.expectOne('/api/customer/bookings/TV-2026-0088/reschedule');
    const updatedBooking = {
      jobNumber: 'TV-2026-0088',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'Dell XPS 13',
      status: 'OPEN',
      canCancel: true,
      expired: false,
      canReschedule: false,
      visitStart: chosenSlot,
      visitEnd: `${nextDate}T12:30:00Z`,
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
      updatedAt: '2026-12-22T09:00:00Z',
    };
    okReq.flush(updatedBooking);
    expect(closeSpy).toHaveBeenCalledWith(updatedBooking);
  });
});
