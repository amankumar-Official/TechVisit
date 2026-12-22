import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, Subject } from 'rxjs';
import { authInterceptor, errorInterceptor } from '../../core/interceptors';
import { SlotOptionDto } from '../../core/models';
import { AuthService, PublicBookingApiService } from '../../core/services';
import { JobCardDetailPageComponent } from './job-card-detail-page.component';

describe('JobCardDetailPageComponent (Phase 6 Repair & Admin Actions)', () => {
  let httpMock: HttpTestingController;
  let authService: AuthService;

  const baseJob = (overrides: Record<string, unknown> = {}) => ({
    id: 21,
    jobNumber: 'TV-2026-0021',
    status: 'IN_REPAIR',
    deviceType: 'LAPTOP',
    deviceBrandModel: 'Lenovo ThinkPad X1',
    serialOrImei: 'SN-X1-21',
    area: 'Indiranagar',
    city: 'Bengaluru',
    postalCode: '560038',
    addressLine: '14, 12th Main',
    visitInstructions: null,
    contactName: 'Ananya Sharma',
    customerName: 'Ananya Sharma',
    customerPhone: '+919876543210',
    customerEmail: null,
    visitStart: '2026-12-15T08:30:00Z',
    visitEnd: '2026-12-15T10:30:00Z',
    acceptedAt: '2026-12-14T09:00:00Z',
    firstDepartedAt: '2026-12-15T08:15:00Z',
    completedAt: null,
    technician: { id: 2, displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002', specialty: 'Laptops' },
    issues: [
      {
        issueId: 'iss-1',
        category: 'POWER_BATTERY',
        symptom: 'Runs only on charger',
        privateDetails: null,
        outcome: 'PENDING',
        resolution: null,
      },
      {
        issueId: 'iss-2',
        category: 'KEYBOARD_INPUT',
        symptom: 'Two keys unresponsive',
        privateDetails: null,
        outcome: 'PENDING',
        resolution: null,
      },
    ],
    diagnosis: 'Degraded battery cell & keyboard membrane',
    estimatedCost: 2000,
    estimateApprovedAt: '2026-12-15T08:40:00Z',
    estimateDecision: 'APPROVED',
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
    createdAt: '2026-12-14T08:00:00Z',
    updatedAt: '2026-12-15T08:40:00Z',
    version: 3,
    ...overrides,
  });

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [JobCardDetailPageComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor, authInterceptor])),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { paramMap: of(convertToParamMap({ id: '21' })) },
        },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('reuses the same Idempotency-Key on part retry, predicts UNRESOLVED for partial fixes, and blocks premature close', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/21').flush(baseJob());
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 5,
        partName: 'Thermal Paste',
        sku: 'TP-01',
        unitPrice: 350.5,
        stockQuantity: 4,
        lowStockThreshold: 5,
        version: 1,
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    // Closing while issues are PENDING must not call POST /close
    component.closeForm.patchValue({ summary: 'Attempt early close' });
    component.submitCloseJob();
    httpMock.expectNone('/api/job-cards/21/close');

    // Re-clicking Record Customer Decision without changing findings/cost/decision must not resend POST /quote
    component.submitQuote();
    httpMock.expectNone('/api/job-cards/21/quote');

    // Add spare part -> simulate transient 500 error -> retry must reuse EXACT same Idempotency-Key
    component.partForm.setValue({ sparePartId: 5, quantityUsed: 2 });
    component.addPart();
    const firstAttempt = httpMock.expectOne('/api/job-cards/21/parts');
    const firstKey = firstAttempt.request.headers.get('Idempotency-Key');
    expect(firstKey).toBeTruthy();
    firstAttempt.flush({ message: 'Temporary error' }, { status: 500, statusText: 'Error' });

    // Error triggers live spare-parts + detail refresh
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 5,
        partName: 'Thermal Paste',
        sku: 'TP-01',
        unitPrice: 350.5,
        stockQuantity: 4,
        lowStockThreshold: 5,
        version: 1,
      },
    ]);
    httpMock.expectOne('/api/job-cards/21').flush(baseJob());

    component.addPart();
    const retryAttempt = httpMock.expectOne('/api/job-cards/21/parts');
    expect(retryAttempt.request.headers.get('Idempotency-Key')).toBe(firstKey);
    retryAttempt.flush(baseJob({ partsSubtotal: 701, totalCost: 827.18, version: 4 }));
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 5,
        partName: 'Thermal Paste',
        sku: 'TP-01',
        unitPrice: 350.5,
        stockQuantity: 2,
        lowStockThreshold: 5,
        version: 2,
      },
    ]);

    // Mark issue 1 FIXED, issue 2 UNRESOLVED -> job must close as UNRESOLVED (never COMPLETED)
    const iss1 = baseJob().issues[0];
    const iss2 = baseJob().issues[1];
    component.getIssueControls(iss1 as never).outcome.setValue('FIXED');
    component.getIssueControls(iss1 as never).resolution.setValue('Replaced DC jack');
    component.saveIssueOutcome(iss1 as never);
    httpMock
      .expectOne('/api/job-cards/21/issues/iss-1')
      .flush(
        baseJob({
          version: 5,
          issues: [
            { ...iss1, outcome: 'FIXED', resolution: 'Replaced DC jack' },
            iss2,
          ],
        }),
      );

    component.getIssueControls(iss2 as never).outcome.setValue('UNRESOLVED');
    component.getIssueControls(iss2 as never).resolution.setValue('Keyboard deck out of stock');
    component.saveIssueOutcome(iss2 as never);
    httpMock
      .expectOne('/api/job-cards/21/issues/iss-2')
      .flush(
        baseJob({
          version: 6,
          issues: [
            { ...iss1, outcome: 'FIXED', resolution: 'Replaced DC jack' },
            { ...iss2, outcome: 'UNRESOLVED', resolution: 'Keyboard deck out of stock' },
          ],
        }),
      );
    httpMock.expectOne(`/api/public/slots?date=${component.scheduleForm.controls.visitDate.value}`).flush([]);

    await fixture.whenStable();
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Schedule Return Visit (Revisit Customer)');
    expect(text).toContain('Close Job as UNRESOLVED');
  });

  it('supports admin tracking-code rotation and hides Download PDF Invoice and Customer & Visit Address', async () => {
    authService.login({ email: 'admin@techvisit.com', password: 'admin123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'admin-jwt',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/21').flush(baseJob({ status: 'COMPLETED', version: 7 }));
    await fixture.whenStable();
    fixture.detectChanges();

    const adminText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(adminText).not.toContain('Download PDF Invoice');
    expect(adminText).not.toContain('Customer & Visit Address');

    const dialog = TestBed.inject(MatDialog);
    vi.spyOn(dialog, 'open').mockReturnValue({
      afterClosed: () => of({ confirmed: true }),
    } as never);

    component.rotateTrackingCode();
    httpMock.expectOne('/api/job-cards/21/tracking-code').flush({
      jobNumber: 'TV-2026-0021',
      trackingCode: 'TV-NEW-ROTATED-CODE',
    });
    httpMock.expectOne('/api/job-cards/21').flush(baseJob({ status: 'COMPLETED', version: 8 }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('TV-NEW-ROTATED-CODE');
  });

  it('reloads spare parts live on Refresh, orders Reported Issues before Closing Checklist, and unlocks ON_SITE revisit quote', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    // Start in IN_REPAIR when inventory is initially empty
    httpMock.expectOne('/api/job-cards/21').flush(baseJob());
    httpMock.expectOne('/api/spare-parts').flush([]);
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const htmlText = host.textContent ?? '';
    expect(htmlText).toContain('Close Job (Save Pending Issues Above)');
    expect(htmlText).toContain('Outcome not saved yet');
    expect(htmlText.indexOf('Reported Issues')).toBeLessThan(htmlText.indexOf('Closing Checklist & Handover'));
    expect(component.getIssueControls(baseJob().issues[0] as never).outcome.value).toBeNull();

    // Clicking top Refresh or Refresh Inventory reloads spare parts when Admin adds stock
    (host.querySelector('[data-testid="refresh-spare-parts-btn"]') as HTMLButtonElement).click();
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 1,
        partName: 'battery',
        sku: 'TSH-BLK-M',
        unitPrice: 300,
        stockQuantity: 10,
        lowStockThreshold: 5,
        version: 0,
      },
      {
        id: 2,
        partName: 'display',
        sku: 'TSH-WHT-M',
        unitPrice: 999,
        stockQuantity: 10,
        lowStockThreshold: 5,
        version: 0,
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    component.refreshDetail();
    httpMock.expectOne('/api/job-cards/21').flush(
      baseJob({
        status: 'ON_SITE',
        diagnosis: 'Degraded battery cell',
        estimatedCost: 1500,
        estimateDecision: 'APPROVED',
        version: 9,
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    // Return-visit ON_SITE job continuing the already-approved charges & scope resumes directly without a duplicate OTP
    component.submitQuote();
    const revisitQuoteReq = httpMock.expectOne('/api/job-cards/21/quote');
    expect(revisitQuoteReq.request.body).toEqual({
      diagnosis: 'Degraded battery cell',
      estimatedCost: 1500,
      decision: 'APPROVED',
      version: 9,
    });
    revisitQuoteReq.flush(
      baseJob({
        status: 'IN_REPAIR',
        diagnosis: 'Degraded battery cell',
        estimatedCost: 1500,
        estimateDecision: 'APPROVED',
        version: 10,
      }),
    );
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 1,
        partName: 'battery',
        sku: 'TSH-BLK-M',
        unitPrice: 300,
        stockQuantity: 10,
        lowStockThreshold: 5,
        version: 0,
      },
    ]);
  });

  it('guards all buttons against rapid 2x/3x in-flight clicks and repeated declined revisions', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/21').flush(baseJob());
    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 1,
        partName: 'battery',
        sku: 'TSH-BLK-M',
        unitPrice: 300,
        stockQuantity: 10,
        lowStockThreshold: 5,
        version: 0,
      },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();

    // Triple-clicking quote submit with a DECLINED revision while in-flight fires exactly 1 request,
    // and repeating the exact same declined revision afterward fires 0 additional requests.
    component.quoteForm.patchValue({
      diagnosis: 'Needs display assembly too',
      estimatedCost: 2500,
      decision: 'DECLINED',
    });
    component.submitQuote();
    component.submitQuote();
    component.submitQuote();
    const declinedReq = httpMock.expectOne('/api/job-cards/21/quote');
    declinedReq.flush(baseJob({ version: 4 }));
    component.submitQuote();
    httpMock.expectNone('/api/job-cards/21/quote');

    // Rapid triple-click on addPart fires 1 request
    component.partForm.setValue({ sparePartId: 1, quantityUsed: 1 });
    component.addPart();
    component.addPart();
    component.addPart();
    const partReq = httpMock.expectOne('/api/job-cards/21/parts');
    partReq.flush(baseJob({ version: 5 }));
    httpMock.expectOne('/api/spare-parts').flush([]);

    // Rapid clicks on Issue 1 + Issue 2 while in-flight fire only Issue 1 to avoid stale version 409,
    // and saving Issue 1 preserves dirty unsaved outcome selected on Issue 2
    const [iss1, iss2] = baseJob().issues;
    component.getIssueControls(iss1 as never).outcome.setValue('FIXED');
    component.getIssueControls(iss2 as never).outcome.setValue('FIXED');
    component.getIssueControls(iss2 as never).outcome.markAsDirty();
    component.saveIssueOutcome(iss1 as never);
    component.saveIssueOutcome(iss1 as never);
    component.saveIssueOutcome(iss2 as never);
    const iss1Req = httpMock.expectOne('/api/job-cards/21/issues/iss-1');
    httpMock.expectNone('/api/job-cards/21/issues/iss-2');
    iss1Req.flush(
      baseJob({
        version: 6,
        issues: [{ ...iss1, outcome: 'FIXED', resolution: null }, iss2],
      }),
    );
    expect(component.getIssueControls(iss2 as never).outcome.value).toBe('FIXED');

    // Rapid triple-click on Save Labor Charge fires 1 request
    component.laborForm.patchValue({ laborCharge: 299, note: '' });
    component.updateLaborCharge();
    component.updateLaborCharge();
    component.updateLaborCharge();
    const laborReq = httpMock.expectOne('/api/job-cards/21/status');
    laborReq.flush(baseJob({ laborCharge: 299, version: 7 }));
  });

  it('preserves dirty resolution edits on already-FIXED sibling issues and typed laborCharge when saving another issue', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    const fixedSibling = {
      issueId: 'iss-2',
      category: 'KEYBOARD_INPUT',
      symptom: 'Two keys unresponsive',
      privateDetails: null,
      outcome: 'FIXED',
      resolution: 'Initial contact cleaning',
    };
    const pendingTarget = baseJob().issues[0];

    httpMock.expectOne('/api/job-cards/21').flush(
      baseJob({
        laborCharge: 150,
        issues: [pendingTarget, fixedSibling],
      }),
    );
    httpMock.expectOne('/api/spare-parts').flush([]);
    await fixture.whenStable();

    // Edit the already-FIXED sibling issue resolution AND edit laborCharge without saving them yet
    const siblingControls = component.getIssueControls(fixedSibling as never);
    siblingControls.resolution.setValue('Replaced complete ribbon cable');
    siblingControls.resolution.markAsDirty();

    component.laborForm.controls.laborCharge.setValue(450);
    component.laborForm.controls.laborCharge.markAsDirty();

    // Save target issue 1 -> server response still carries old sibling resolution & old laborCharge 150
    const targetControls = component.getIssueControls(pendingTarget as never);
    targetControls.outcome.setValue('FIXED');
    targetControls.resolution.setValue('Installed new DC jack');
    component.saveIssueOutcome(pendingTarget as never);

    httpMock.expectOne('/api/job-cards/21/issues/iss-1').flush(
      baseJob({
        laborCharge: 150,
        version: 4,
        issues: [
          { ...pendingTarget, outcome: 'FIXED', resolution: 'Installed new DC jack' },
          fixedSibling,
        ],
      }),
    );

    expect(siblingControls.resolution.value).toBe('Replaced complete ribbon cable');
    expect(component.laborForm.controls.laborCharge.value).toBe(450);
  });

  it('cancels superseded return-visit slot loads via switchMap and rejects stale date mismatches', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/21').flush(
      baseJob({
        status: 'WAITING_FOR_PARTS',
        estimatedCost: 2000,
      }),
    );
    const initialDate = component.scheduleForm.controls.visitDate.value;
    httpMock.expectOne(`/api/public/slots?date=${initialDate}`).flush([
      {
        visitStart: `${initialDate}T08:30:00Z`,
        visitEnd: `${initialDate}T10:30:00Z`,
        timeZone: 'Asia/Kolkata',
      },
    ]);

    component.scheduleForm.controls.visitDate.setValue('2026-12-24');
    component.onScheduleDateChange('2026-12-24');
    const reqDec24 = httpMock.expectOne('/api/public/slots?date=2026-12-24');
    expect(component.scheduleForm.controls.visitStart.value).toBe('');

    component.scheduleForm.controls.visitDate.setValue('2026-12-25');
    component.onScheduleDateChange('2026-12-25');
    expect(reqDec24.cancelled).toBe(true);
    const reqDec25 = httpMock.expectOne('/api/public/slots?date=2026-12-25');

    // Submit while loading is ignored
    component.submitRevisit();
    httpMock.expectNone('/api/job-cards/21/revisit');

    reqDec25.flush([
      {
        visitStart: '2026-12-25T08:30:00Z',
        visitEnd: '2026-12-25T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    await fixture.whenStable();
    expect(component.scheduleForm.controls.visitStart.value).toBe('2026-12-25T08:30:00Z');

    // Out-of-order late emission on synthetic slow stream must never overwrite active date
    const publicBookingApi = TestBed.inject(PublicBookingApiService);
    const streams = new Map<string, Subject<SlotOptionDto[]>>();
    vi.spyOn(publicBookingApi, 'getSlots').mockImplementation((dateIso) => {
      const subject = new Subject<SlotOptionDto[]>();
      streams.set(dateIso, subject);
      return subject.asObservable();
    });
    component.scheduleForm.controls.visitDate.setValue('2026-12-26');
    component.onScheduleDateChange('2026-12-26');
    const dec26Stream = streams.get('2026-12-26')!;
    component.scheduleForm.controls.visitDate.setValue('2026-12-27');
    component.onScheduleDateChange('2026-12-27');
    const dec27Stream = streams.get('2026-12-27')!;

    dec27Stream.next([
      {
        visitStart: '2026-12-27T08:30:00Z',
        visitEnd: '2026-12-27T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    dec26Stream.next([
      {
        visitStart: '2026-12-26T08:30:00Z',
        visitEnd: '2026-12-26T10:30:00Z',
        timeZone: 'Asia/Kolkata',
      },
    ]);
    expect(component.scheduleForm.controls.visitDate.value).toBe('2026-12-27');
    expect(component.scheduleForm.controls.visitStart.value).toBe('2026-12-27T08:30:00Z');
  });

  it('locks future workflow steps until the current step passes and requires 6-digit OTP for APPROVED quotes', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    // At ACCEPTED: only Step 1 (Start Travel) is active; Steps 2-6 are visibly rendered but strictly locked
    httpMock.expectOne('/api/job-cards/21').flush(
      baseJob({
        status: 'ACCEPTED',
        firstDepartedAt: null,
        diagnosis: null,
        estimatedCost: null,
        estimateApprovedAt: null,
        estimateDecision: null,
        version: 1,
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const step1Btn = host.querySelector('[data-testid="step-1-btn"]') as HTMLButtonElement;
    const step2Btn = host.querySelector('[data-testid="step-2-btn"]') as HTMLButtonElement;
    const step3Btn = host.querySelector('[data-testid="step-3-btn"]') as HTMLButtonElement;
    const step4PartBtn = host.querySelector('[data-testid="step-4-part-btn"]') as HTMLButtonElement;
    const step6Btn = host.querySelector('[data-testid="step-6-btn"]') as HTMLButtonElement;

    expect(step1Btn.disabled).toBe(false);
    expect(step2Btn.disabled).toBe(true);
    expect(step3Btn.disabled).toBe(true);
    expect(step4PartBtn.disabled).toBe(true);
    expect(step6Btn.disabled).toBe(true);

    // Calling out-of-order methods sends zero HTTP requests
    component.advanceStage('ON_SITE');
    component.submitQuote();
    component.addPart();
    component.submitCloseJob();
    httpMock.expectNone('/api/job-cards/21/status');
    httpMock.expectNone('/api/job-cards/21/quote');
    httpMock.expectNone('/api/job-cards/21/parts');
    httpMock.expectNone('/api/job-cards/21/close');

    // Step 1 -> ON_THE_WAY unlocks Step 2 while Steps 3-6 stay locked
    component.advanceStage('ON_THE_WAY');
    httpMock.expectOne('/api/job-cards/21/status').flush(
      baseJob({
        status: 'ON_THE_WAY',
        diagnosis: null,
        estimatedCost: null,
        estimateApprovedAt: null,
        estimateDecision: null,
        version: 2,
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect((host.querySelector('[data-testid="step-1-btn"]') as HTMLButtonElement).disabled).toBe(true);
    expect((host.querySelector('[data-testid="step-2-btn"]') as HTMLButtonElement).disabled).toBe(false);
    expect((host.querySelector('[data-testid="step-3-btn"]') as HTMLButtonElement).disabled).toBe(true);
    expect((host.querySelector('[data-testid="step-4-part-btn"]') as HTMLButtonElement).disabled).toBe(true);

    // Step 2 -> ON_SITE unlocks Step 3 while Steps 4-6 stay locked
    component.advanceStage('ON_SITE');
    httpMock.expectOne('/api/job-cards/21/status').flush(
      baseJob({
        status: 'ON_SITE',
        diagnosis: null,
        estimatedCost: null,
        estimateApprovedAt: null,
        estimateDecision: null,
        version: 3,
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect((host.querySelector('[data-testid="step-2-btn"]') as HTMLButtonElement).disabled).toBe(true);
    expect((host.querySelector('[data-testid="step-3-btn"]') as HTMLButtonElement).disabled).toBe(false);
    expect((host.querySelector('[data-testid="step-4-part-btn"]') as HTMLButtonElement).disabled).toBe(true);

    // Step 3 APPROVED quote without 6-digit OTP is rejected before hitting API
    component.quoteForm.patchValue({
      diagnosis: 'Thermal paste dry and DC jack loose',
      estimatedCost: 1500,
      decision: 'APPROVED',
      approvalOtp: '123',
    });
    component.submitQuote();
    httpMock.expectNone('/api/job-cards/21/quote');

    // Valid 6-digit customer OTP succeeds and unlocks Step 4 & Step 5
    component.quoteForm.controls.approvalOtp.setValue('654321');
    component.submitQuote();
    const quoteReq = httpMock.expectOne('/api/job-cards/21/quote');
    expect(quoteReq.request.body).toEqual({
      diagnosis: 'Thermal paste dry and DC jack loose',
      estimatedCost: 1500,
      decision: 'APPROVED',
      approvalOtp: '654321',
      version: 3,
    });
    quoteReq.flush(
      baseJob({
        status: 'IN_REPAIR',
        diagnosis: 'Thermal paste dry and DC jack loose',
        estimatedCost: 1500,
        estimateDecision: 'APPROVED',
        version: 4,
      }),
    );
    httpMock.expectOne('/api/spare-parts').flush([]);
    await fixture.whenStable();
    fixture.detectChanges();

    expect((host.querySelector('[data-testid="step-4-part-btn"]') as HTMLButtonElement).disabled).toBe(false);
    expect((host.querySelector('[data-testid="step-6-btn"]') as HTMLButtonElement).disabled).toBe(true);

    // Fix both issues to unlock Step 6, then enforce final Completion OTP #2 for COMPLETED close
    const [i1, i2] = baseJob().issues;
    component.getIssueControls(i1 as never).outcome.setValue('FIXED');
    component.getIssueControls(i1 as never).resolution.setValue('Reballed power IC');
    component.saveIssueOutcome(i1 as never);
    httpMock.expectOne('/api/job-cards/21/issues/iss-1').flush(
      baseJob({
        status: 'IN_REPAIR',
        version: 5,
        issues: [{ ...i1, outcome: 'FIXED', resolution: 'Reballed power IC' }, i2],
      }),
    );
    component.getIssueControls(i2 as never).outcome.setValue('FIXED');
    component.getIssueControls(i2 as never).resolution.setValue('Replaced keys');
    component.saveIssueOutcome(i2 as never);
    httpMock.expectOne('/api/job-cards/21/issues/iss-2').flush(
      baseJob({
        status: 'IN_REPAIR',
        version: 6,
        issues: [
          { ...i1, outcome: 'FIXED', resolution: 'Reballed power IC' },
          { ...i2, outcome: 'FIXED', resolution: 'Replaced keys' },
        ],
      }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect((host.querySelector('[data-testid="step-6-btn"]') as HTMLButtonElement).disabled).toBe(false);
    component.closeForm.patchValue({ summary: 'All work fixed cleanly' });
    component.submitCloseJob();
    httpMock.expectNone('/api/job-cards/21/close');

    component.closeForm.controls.completionOtp.setValue('778899');
    component.submitCloseJob();
    const closeReq = httpMock.expectOne('/api/job-cards/21/close');
    expect(closeReq.request.body).toEqual({
      summary: 'All work fixed cleanly',
      completionOtp: '778899',
      version: 6,
    });
    closeReq.flush(baseJob({ status: 'COMPLETED', version: 7 }));
  });

  it('shows customer revisit scheduler on UNRESOLVED jobs and allows rescheduling', async () => {
    authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'tech-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });

    const fixture = TestBed.createComponent(JobCardDetailPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne('/api/job-cards/21').flush(
      baseJob({
        status: 'UNRESOLVED',
        version: 8,
        issues: [
          { ...baseJob().issues[0], outcome: 'FIXED', resolution: 'Fixed power cable' },
          { ...baseJob().issues[1], outcome: 'UNRESOLVED', resolution: 'Need new keycap set' },
        ],
      }),
    );
    const initialDate = component.scheduleForm.controls.visitDate.value;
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
    expect(host.querySelector('[data-testid="tech-revisit-card"]')).not.toBeNull();
    expect(host.textContent).toContain('Schedule Return Visit (Revisit Customer)');

    const toggleBtn = host.querySelector<HTMLButtonElement>(
      '[data-testid="toggle-timeline-btn"]',
    )!;
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('[data-testid="timeline-body"]')).toBeNull();

    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelector('[data-testid="timeline-body"]')).not.toBeNull();

    toggleBtn.click();
    fixture.detectChanges();
    expect(toggleBtn.getAttribute('aria-expanded')).toBe('false');
    expect(host.querySelector('[data-testid="timeline-body"]')).toBeNull();
  });

  it('disables Step 1 Start Travel with countdown before earliest departure time and auto-enables on threshold', () => {
    vi.useFakeTimers();
    try {
      const baseNow = new Date('2026-12-23T07:28:00Z'); // 12:58 PM IST
      vi.setSystemTime(baseNow);

      authService.login({ email: 'tech1@techvisit.com', password: 'tech123' }).subscribe();
      httpMock.expectOne('/api/auth/login').flush({
        token: 'tech-jwt',
        email: 'tech1@techvisit.com',
        fullName: 'Rohan Verma',
        role: 'TECHNICIAN',
      });

      const fixture = TestBed.createComponent(JobCardDetailPageComponent);
      fixture.detectChanges();

      httpMock.expectOne('/api/job-cards/21').flush(
        baseJob({
          status: 'ACCEPTED',
          firstDepartedAt: null,
          visitStart: '2026-12-23T08:30:00Z', // 2:00 PM IST
          visitEnd: '2026-12-23T10:30:00Z',
          canStartTravel: false,
          earliestDepartureTime: '2026-12-23T07:30:00Z', // 1:00 PM IST
          version: 1,
        }),
      );
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const step1Btn = host.querySelector<HTMLButtonElement>('[data-testid="step-1-btn"]')!;
      expect(step1Btn.disabled).toBe(true);
      expect(host.querySelector('[data-testid="departure-gate-notice"]')?.textContent).toContain(
        'You can start travelling at 1:00 PM, 60',
      );
      expect(host.querySelector('[data-testid="departure-countdown"]')?.textContent).toContain(
        'Available in 2 minutes',
      );

      // Advance 2 minutes across 1:00 PM threshold -> auto-enables without refresh
      vi.advanceTimersByTime(120_000);
      fixture.detectChanges();
      expect(step1Btn.disabled).toBe(false);
      expect(host.querySelector('[data-testid="departure-gate-notice"]')).toBeNull();

      step1Btn.click();
      const statusReq = httpMock.expectOne('/api/job-cards/21/status');
      expect(statusReq.request.body.status).toBe('ON_THE_WAY');
      statusReq.flush(baseJob({ status: 'ON_THE_WAY', version: 2 }));
      fixture.detectChanges();

      fixture.destroy();
    } finally {
      vi.useRealTimers();
    }
  });
});
