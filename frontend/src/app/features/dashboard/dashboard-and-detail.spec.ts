import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of, Subject } from 'rxjs';
import { AuthService, PublicBookingApiService } from '../../core/services';
import { SlotOptionDto } from '../../core/models';
import { LoginPageComponent } from '../auth/login-page.component';
import { AdminCreateJobPageComponent } from '../job-cards/admin-create-job-page.component';
import { JobCardDetailPageComponent } from '../job-cards/job-card-detail-page.component';
import { DashboardPageComponent } from './dashboard-page.component';

describe('Staff Login, Admin Dashboard, Phone Intake & Technician Controls', () => {
  let httpMock: HttpTestingController;
  let router: Router;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        LoginPageComponent,
        DashboardPageComponent,
        JobCardDetailPageComponent,
        AdminCreateJobPageComponent,
      ],
      providers: [
        provideRouter([
          { path: 'dashboard', children: [] },
          { path: 'workbench', children: [] },
          { path: 'my-requests', children: [] },
          { path: 'book', children: [] },
          { path: 'job-cards/new', children: [] },
          { path: 'inventory', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ id: '15' })) },
        },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('routes ADMIN to /dashboard and TECHNICIAN to /workbench on login', async () => {
    const fixture = TestBed.createComponent(LoginPageComponent);
    const component = fixture.componentInstance;
    const navSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    component.loginForm.setValue({ email: 'tech1@techvisit.com', password: 'tech123' });
    component.onSubmit();
    httpMock.expectOne('/api/auth/login').flush({
      token: 't1',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    expect(navSpy).toHaveBeenCalledWith('/workbench');

    component.loginForm.setValue({ email: 'admin@techvisit.com', password: 'admin123' });
    component.onSubmit();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'a1',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    expect(navSpy).toHaveBeenCalledWith('/dashboard');

    component.loginForm.setValue({ email: 'ananya@example.test', password: 'cust123' });
    component.onSubmit();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'c1',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    expect(navSpy).toHaveBeenCalledWith('/my-requests');

    TestBed.inject(AuthService).logout(false);
    expect(TestBed.inject(AuthService).isAuthenticated()).toBe(false);

    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('mat-tab-group')).toBeNull();
    (compiled.querySelector('[data-testid="switch-to-register-btn"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Create Customer Account');

    component.registerForm.setValue({
      fullName: 'Vikram Patel',
      phone: '9123456789',
      email: 'vikram@example.test',
      password: 'password123',
      confirmPassword: 'password123',
      verificationJobNumber: '',
      verificationTrackingCode: '',
    });
    component.onRegisterSubmit();
    httpMock.expectOne('/api/auth/register').flush({
      email: 'vikram@example.test',
      fullName: 'Vikram Patel',
      role: 'CUSTOMER',
    });
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Welcome to TechVisit');
    expect(component.loginForm.controls.email.value).toBe('vikram@example.test');
    expect(TestBed.inject(AuthService).isAuthenticated()).toBe(false);
  });

  it('loads accepted job details and handles pre-departure release', async () => {
    const dialog = TestBed.inject(MatDialog);
    vi.spyOn(dialog, 'open').mockReturnValue({
      afterClosed: () => of({ confirmed: true, reason: 'Schedule conflict' }),
    } as never);

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/15').flush({
      id: 15,
      jobNumber: 'TV-2026-0015',
      status: 'ACCEPTED',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      serialOrImei: null,
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14, 12th Main Road',
      visitInstructions: 'Intercom 204',
      contactName: 'Ananya Sharma',
      customerName: 'Ananya Sharma',
      customerPhone: '+919876543210',
      customerEmail: 'ananya@example.test',
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      acceptedAt: '2026-12-14T10:00:00Z',
      firstDepartedAt: null,
      completedAt: null,
      technician: { id: 2, displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002', specialty: 'Laptops' },
      issues: [
        {
          issueId: '1',
          category: 'POWER_BATTERY',
          symptom: 'Runs only on charger',
          privateDetails: 'Battery slightly warm',
          outcome: 'PENDING',
          resolution: null,
        },
      ],
      diagnosis: null,
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      parts: [],
      partsSubtotal: 0,
      laborCharge: 0,
      taxPercent: 18,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      closingSummary: null,
      timeline: [],
      createdAt: '2026-12-14T09:00:00Z',
      updatedAt: '2026-12-14T10:00:00Z',
      version: 1,
    });

    await fixture.whenStable();
    fixture.detectChanges();
    const compiledText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(compiledText).toContain('Ananya Sharma');

    component.releaseToQueue();
    const releaseReq = httpMock.expectOne('/api/job-cards/15/release');
    expect(releaseReq.request.body).toEqual({ reason: 'Schedule conflict', version: 1 });
    releaseReq.flush({ jobNumber: 'TV-2026-0015', status: 'OPEN' });
    httpMock.expectOne('/api/job-cards/15').flush({
      id: 15,
      jobNumber: 'TV-2026-0015',
      status: 'OPEN',
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      serialOrImei: null,
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14, 12th Main Road',
      visitInstructions: null,
      contactName: 'Ananya Sharma',
      customerName: 'Ananya Sharma',
      customerPhone: '+919876543210',
      customerEmail: null,
      visitStart: '2026-12-15T08:30:00Z',
      visitEnd: '2026-12-15T10:30:00Z',
      acceptedAt: null,
      firstDepartedAt: null,
      completedAt: null,
      technician: null,
      issues: [],
      diagnosis: null,
      estimatedCost: null,
      estimateApprovedAt: null,
      estimateDecision: null,
      parts: [],
      partsSubtotal: 0,
      laborCharge: 0,
      taxPercent: 18,
      taxAmount: 0,
      totalCost: 0,
      advancePaid: 0,
      balanceDue: 0,
      closingSummary: null,
      timeline: [],
      createdAt: '2026-12-14T09:00:00Z',
      updatedAt: '2026-12-14T10:05:00Z',
      version: 2,
    });
  });

  it('loads admin KPIs, technicians, active toggle, and job table on /dashboard', async () => {
    const fixture = TestBed.createComponent(DashboardPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/dashboard/summary').flush({
      pendingJobs: 1,
      inProgressJobs: 1,
      repairedToday: 1,
      lowStockPartsCount: 1,
      totalRevenue: 1180,
      unresolvedJobs: 0,
      expiredOpenJobs: 0,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    httpMock.expectOne('/api/users/technicians').flush([
      { id: 2, fullName: 'Rohan Verma', specialty: 'Laptops', active: true },
    ]);

    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Rohan Verma');

    component.toggleTechnicianActive({ id: 2, fullName: 'Rohan Verma', specialty: 'Laptops', active: true });
    const patchReq = httpMock.expectOne('/api/users/technicians/2/active');
    expect(patchReq.request.body).toEqual({ active: false });
    patchReq.flush({ id: 2, fullName: 'Rohan Verma', specialty: 'Laptops', active: false });
    httpMock.expectOne('/api/users/technicians').flush([
      { id: 2, fullName: 'Rohan Verma', specialty: 'Laptops', active: false },
    ]);
  });

  it('looks up customer by phone and creates OPEN phone booking on /job-cards/new', async () => {
    const fixture = TestBed.createComponent(AdminCreateJobPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne((r) => r.url.startsWith('/api/public/slots')).flush([
      {
        visitStart: `${component.minDateIso}T08:30:00Z`,
        visitEnd: `${component.minDateIso}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();

    component.form.controls.phone.setValue('9876543210');
    component.lookupCustomer();
    const lookupReq = httpMock.expectOne('/api/customers/lookup');
    expect(lookupReq.request.body).toEqual({ phone: '9876543210' });
    lookupReq.flush({
      found: true,
      customer: {
        id: 1,
        name: 'Ananya Sharma',
        phone: '+919876543210',
        email: 'ananya@example.test',
        createdAt: '2026-12-14T08:00:00Z',
      },
    });

    expect(component.form.controls.name.value).toBe('Ananya Sharma');

    component.form.patchValue({
      deviceType: 'LAPTOP',
      deviceBrandModel: 'ThinkPad X1',
      serialOrImei: 'SN-1234',
      area: 'Indiranagar',
      city: 'Bengaluru',
      postalCode: '560038',
      addressLine: '14 Main',
      advancePaid: 250,
    });
    component.reportedIssues.at(0).patchValue({
      category: 'POWER_BATTERY',
      symptom: 'Battery issue',
    });

    component.submitPhoneBooking();
    const createReq = httpMock.expectOne('/api/job-cards');
    expect(createReq.request.body.serialOrImei).toBe('SN-1234');
    expect(createReq.request.body.advancePaid).toBe(250);
    createReq.flush({
      jobId: 42,
      jobNumber: 'TV-2026-0042',
      trackingCode: 'TV-ADMIN-CODE-42',
      status: 'OPEN',
      visitStart: `${component.minDateIso}T08:30:00Z`,
      visitEnd: `${component.minDateIso}T10:30:00Z`,
    });

    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('TV-2026-0042');
  });

  it('prevents out-of-order late slot responses from populating AdminCreateJobPageComponent', async () => {
    const publicBookingApi = TestBed.inject(PublicBookingApiService);
    const streams = new Map<string, Subject<SlotOptionDto[]>>();
    vi.spyOn(publicBookingApi, 'getSlots').mockImplementation((dateIso) => {
      const subject = new Subject<SlotOptionDto[]>();
      streams.set(dateIso, subject);
      return subject.asObservable();
    });

    const fixture = TestBed.createComponent(AdminCreateJobPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    streams.get(component.minDateIso)?.next([
      {
        visitStart: `${component.minDateIso}T08:30:00Z`,
        visitEnd: `${component.minDateIso}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);
    streams.get(component.minDateIso)?.complete();

    component.form.controls.visitDate.setValue('2026-12-20');
    component.onDateChange('2026-12-20');
    const dec20Stream = streams.get('2026-12-20')!;

    component.form.controls.visitDate.setValue('2026-12-21');
    component.onDateChange('2026-12-21');
    const dec21Stream = streams.get('2026-12-21')!;

    // Submit blocked while slots load
    component.submitPhoneBooking();
    httpMock.expectNone('/api/job-cards');

    dec21Stream.next([
      {
        visitStart: '2026-12-21T08:30:00Z',
        visitEnd: '2026-12-21T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    // Late out-of-order emission from unsubscribed/old stream must not overwrite Dec 21
    dec20Stream.next([
      {
        visitStart: '2026-12-20T08:30:00Z',
        visitEnd: '2026-12-20T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);

    expect(component.form.controls.visitStart.value).toBe('2026-12-21T08:30:00Z');
  });
});
