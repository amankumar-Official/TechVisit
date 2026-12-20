import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Subject } from 'rxjs';
import { SlotOptionDto } from '../../core/models';
import { AuthService, PublicBookingApiService } from '../../core/services';
import { BookingPageComponent } from './booking-page.component';

describe('BookingPageComponent', () => {
  let httpMock: HttpTestingController;
  let router: Router;
  let bookingApi: PublicBookingApiService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [BookingPageComponent],
      providers: [
        provideRouter([{ path: 'track', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    bookingApi = TestBed.inject(PublicBookingApiService);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('validates phone & contact leaks, manages 3-symptom FormArray, submits and hands off to /track in memory', async () => {
    const fixture = TestBed.createComponent(BookingPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    const expectedDate = component.minDateIso;
    const slotsReq = httpMock.expectOne((r) => r.url.startsWith('/api/public/slots'));
    slotsReq.flush([
      {
        visitStart: `${expectedDate}T08:30:00Z`,
        visitEnd: `${expectedDate}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();

    // Validate phone & contact leak in symptom
    component.bookingForm.controls.phone.setValue('12345');
    expect(component.bookingForm.controls.phone.hasError('invalidIndianPhone')).toBe(true);

    component.reportedIssues.at(0).controls.symptom.setValue('Call me at 9876543210');
    expect(component.reportedIssues.at(0).controls.symptom.hasError('contactLeak')).toBe(true);

    // Add two more problems (3 total) and verify remove works down to 1 minimum
    component.addIssue();
    component.addIssue();
    component.addIssue();
    expect(component.reportedIssues.length).toBe(4);
    component.removeIssue(3);
    expect(component.reportedIssues.length).toBe(3);

    // Fill 3-symptom laptop request
    component.bookingForm.patchValue({
      name: 'Ananya Sharma',
      phone: '+91 98765-43210',
      email: 'ananya@example.test',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'Lenovo ThinkPad X1 Carbon',
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14, 12th Main Road',
      visitInstructions: 'Secret intercom 204',
    });

    component.reportedIssues.at(0).patchValue({
      category: 'POWER_BATTERY',
      symptom: 'Laptop runs only on its charger',
      privateDetails: 'Battery slightly warm',
    });
    component.reportedIssues.at(1).patchValue({
      category: 'THERMAL_COOLING',
      symptom: 'Overheats during calls',
      privateDetails: '',
    });
    component.reportedIssues.at(2).patchValue({
      category: 'KEYBOARD_INPUT',
      symptom: 'Two keys unresponsive',
      privateDetails: 'Water splash last week',
    });
    fixture.detectChanges();

    // Queue preview is permanently removed
    const hostEl = fixture.nativeElement as HTMLElement;
    expect(hostEl.querySelector('.tv-preview-card')).toBeNull();
    expect(hostEl.querySelector('[data-testid="toggle-queue-preview-btn"]')).toBeNull();

    component.submitBooking();
    const postReq = httpMock.expectOne('/api/public/requests');
    expect(postReq.request.method).toBe('POST');
    expect(postReq.request.body.reportedIssues.length).toBe(3);
    postReq.flush({
      jobNumber: 'TV-2026-0001',
      trackingCode: 'TV-SECRET-CODE-123',
      status: 'OPEN',
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
    });

    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('[data-testid="created-job-number"]')?.textContent?.trim()).toBe(
      'TV-2026-0001',
    );
    expect(
      compiled.querySelector('[data-testid="created-tracking-code"]')?.textContent?.trim(),
    ).toBe('TV-SECRET-CODE-123');

    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    (compiled.querySelector('.tv-track-handoff-btn') as HTMLButtonElement).click();

    expect(navSpy).toHaveBeenCalledWith(['/track']);
    expect(bookingApi.consumePendingTrackingHandoff()).toEqual({
      jobNumber: 'TV-2026-0001',
      trackingCode: 'TV-SECRET-CODE-123',
    });
  });

  it('pre-fills signed-in customer contact profile on init and preserves it for another booking', async () => {
    const authService = TestBed.inject(AuthService);
    authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-jwt',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });

    const fixture = TestBed.createComponent(BookingPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    const sampleSlots = [
      {
        visitStart: `${component.minDateIso}T08:30:00Z`,
        visitEnd: `${component.minDateIso}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ];
    httpMock.expectOne((r) => r.url.startsWith('/api/public/slots')).flush(sampleSlots);
    httpMock.expectOne('/api/customer/profile').flush({
      fullName: 'Ananya Sharma',
      phone: '+919876543210',
      email: 'ananya@example.test',
    });
    await fixture.whenStable();

    expect(component.bookingForm.controls.name.value).toBe('Ananya Sharma');
    expect(component.bookingForm.controls.phone.value).toBe('+919876543210');
    expect(component.bookingForm.controls.email.value).toBe('ananya@example.test');

    component.startAnotherBooking();
    httpMock.expectOne((r) => r.url.startsWith('/api/public/slots')).flush(sampleSlots);
    expect(component.bookingForm.controls.phone.value).toBe('+919876543210');

    // Rapid 3x click on Submit Repair Request fires only 1 POST /api/public/requests
    component.bookingForm.patchValue({
      deviceBrandModel: 'Dell XPS 13',
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14 Main Rd',
    });
    component.reportedIssues.at(0).patchValue({ symptom: 'Overheats badly' });
    component.submitBooking();
    component.submitBooking();
    component.submitBooking();
    const singlePost = httpMock.expectOne('/api/public/requests');
    singlePost.flush({
      jobNumber: 'TV-2026-0009',
      trackingCode: 'TV-CODE-9',
      status: 'OPEN',
      visitStart: `${component.minDateIso}T08:30:00Z`,
      visitEnd: `${component.minDateIso}T10:30:00Z`,
    });
  });

  it('cancels superseded slot loads with switchMap and ignores late responses for prior dates', async () => {
    const fixture = TestBed.createComponent(BookingPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne(`/api/public/slots?date=${component.minDateIso}`).flush([
      {
        visitStart: `${component.minDateIso}T08:30:00Z`,
        visitEnd: `${component.minDateIso}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);

    // Rapid date switch from 2026-12-20 to 2026-12-21 must cancel the 2026-12-20 XHR immediately
    component.bookingForm.controls.visitDate.setValue('2026-12-20');
    component.onDateChange('2026-12-20');
    const reqDec20 = httpMock.expectOne('/api/public/slots?date=2026-12-20');
    expect(component.bookingForm.controls.visitStart.value).toBe('');

    component.bookingForm.controls.visitDate.setValue('2026-12-21');
    component.onDateChange('2026-12-21');
    expect(reqDec20.cancelled).toBe(true);
    const reqDec21 = httpMock.expectOne('/api/public/slots?date=2026-12-21');

    // Submit blocked while slotsLoading() is true
    component.bookingForm.patchValue({
      name: 'Ananya Sharma',
      phone: '9876543210',
      deviceBrandModel: 'ThinkPad X1',
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14 Main',
      visitStart: '2026-12-20T08:30:00Z',
    });
    component.reportedIssues.at(0).patchValue({ symptom: 'Battery drains fast' });
    component.submitBooking();
    httpMock.expectNone('/api/public/requests');

    reqDec21.flush([
      {
        visitStart: '2026-12-21T08:30:00Z',
        visitEnd: '2026-12-21T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();
    expect(component.bookingForm.controls.visitStart.value).toBe('2026-12-21T08:30:00Z');

    // Even if date is changed out-of-sync without matching slots, submit refuses mismatched date
    component.bookingForm.controls.visitDate.setValue('2026-12-22');
    component.submitBooking();
    httpMock.expectNone('/api/public/requests');

    // Out-of-order late emission on synthetic slow stream must never repopulate slots or change date
    const streams = new Map<string, Subject<SlotOptionDto[]>>();
    vi.spyOn(bookingApi, 'getSlots').mockImplementation((dateIso) => {
      const subject = new Subject<SlotOptionDto[]>();
      streams.set(dateIso, subject);
      return subject.asObservable();
    });
    component.bookingForm.controls.visitDate.setValue('2026-12-23');
    component.onDateChange('2026-12-23');
    const dec23Stream = streams.get('2026-12-23')!;
    component.bookingForm.controls.visitDate.setValue('2026-12-24');
    component.onDateChange('2026-12-24');
    const dec24Stream = streams.get('2026-12-24')!;

    dec24Stream.next([
      {
        visitStart: '2026-12-24T08:30:00Z',
        visitEnd: '2026-12-24T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    dec23Stream.next([
      {
        visitStart: '2026-12-23T08:30:00Z',
        visitEnd: '2026-12-23T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    expect(component.bookingForm.controls.visitDate.value).toBe('2026-12-24');
    expect(component.bookingForm.controls.visitStart.value).toBe('2026-12-24T08:30:00Z');
  });

  it('shows a retry when availability fails and keeps the date the customer selected', () => {
    const fixture = TestBed.createComponent(BookingPageComponent);
    fixture.detectChanges();
    const day = fixture.componentInstance.minDateIso;
    const failed = httpMock.expectOne(
      (r) => r.url === '/api/public/slots' && r.params.get('date') === day,
    );
    failed.flush(null, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tv-empty-slots')?.textContent).toContain('Try again');
    el.querySelector<HTMLButtonElement>('.tv-empty-slots button')!.click();
    httpMock
      .expectOne((r) => r.url === '/api/public/slots' && r.params.get('date') === day)
      .flush([
        { visitStart: day + 'T08:30:00Z', visitEnd: day + 'T10:30:00Z', timeZone: 'Asia/Kolkata' },
      ]);
    fixture.detectChanges();
    expect(el.querySelectorAll('.tv-slot-option').length).toBe(1);
    expect(fixture.componentInstance.bookingForm.controls.visitDate.value).toBe(day);
  });

  it('requires a model and symptom before advancing, and keeps details when going back', () => {
    const fixture = TestBed.createComponent(BookingPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();
    const day = component.minDateIso;
    httpMock
      .expectOne((r) => r.url === '/api/public/slots')
      .flush([
        { visitStart: day + 'T08:30:00Z', visitEnd: day + 'T10:30:00Z', timeZone: 'Asia/Kolkata' },
      ]);
    const el = fixture.nativeElement as HTMLElement;
    const next = el.querySelector<HTMLButtonElement>('.tv-submit-btn')!;
    next.click();
    fixture.detectChanges();
    expect(el.querySelector('[aria-current]')?.textContent).toContain('Device');
    component.bookingForm.controls.deviceBrandModel.setValue('IdeaPad 5');
    component.reportedIssues.at(0).controls.symptom.setValue('Turns off randomly');
    next.click();
    fixture.detectChanges();
    expect(el.querySelector('[aria-current]')?.textContent).toContain('Visit time');
    expect(el.querySelector('.tv-booking-form')?.classList.contains('ng-submitted')).toBe(false);
    next.click();
    fixture.detectChanges();
    expect(el.querySelector('[aria-current]')?.textContent).toContain('Address');
    expect(el.querySelector('.tv-booking-form')?.classList.contains('ng-submitted')).toBe(false);
    expect(component.bookingForm.controls.area.touched).toBe(false);
    expect(component.bookingForm.controls.postalCode.touched).toBe(false);
    expect(component.bookingForm.controls.addressLine.touched).toBe(false);
    el.querySelector<HTMLButtonElement>('.booking-steps li.done button')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[aria-current]')?.textContent).toContain('Device');
    expect(component.reportedIssues.at(0).controls.symptom.value).toBe('Turns off randomly');
    httpMock.expectNone('/api/public/requests');
  });
});
