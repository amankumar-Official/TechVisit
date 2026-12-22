import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor, errorInterceptor } from '../../core/interceptors';
import { WorkbenchPageComponent } from './workbench-page.component';

describe('WorkbenchPageComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WorkbenchPageComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([errorInterceptor, authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  const sampleAvailable = {
    id: 10,
    jobNumber: 'TV-2026-0001',
    deviceType: 'LAPTOP' as const,
    deviceBrandModel: 'ThinkPad X1',
    issues: [
      { category: 'POWER_BATTERY' as const, symptom: 'Runs only on charger' },
      { category: 'THERMAL_COOLING' as const, symptom: 'Overheats' },
      { category: 'KEYBOARD_INPUT' as const, symptom: 'Two keys unresponsive' },
    ],
    area: 'Indiranagar',
    city: 'Bengaluru',
    visitStart: '2026-12-15T08:30:00Z',
    visitEnd: '2026-12-15T10:30:00Z',
    version: 0,
  };

  it('accepts an open job with all 3 symptoms and switches to My Visits', async () => {
    const fixture = TestBed.createComponent(WorkbenchPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [sampleAvailable],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Two keys unresponsive');

    component.acceptVisit(sampleAvailable);
    const acceptReq = httpMock.expectOne('/api/job-cards/10/accept');
    expect(acceptReq.request.body).toEqual({ version: 0 });
    acceptReq.flush({
      id: 10,
      jobNumber: 'TV-2026-0001',
      status: 'ACCEPTED',
    });

    // Refreshes both queues on acceptance
    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [
        {
          id: 10,
          jobNumber: 'TV-2026-0001',
          deviceType: 'LAPTOP',
          deviceBrandModel: 'ThinkPad X1',
          status: 'ACCEPTED',
          area: 'Indiranagar',
          city: 'Bengaluru',
          visitStart: '2026-12-15T08:30:00Z',
          visitEnd: '2026-12-15T10:30:00Z',
          technician: { id: 2, displayName: 'Rohan Verma', staffReference: 'TV-TECH-0002', specialty: null },
          contactName: 'Ananya Sharma',
          customerPhone: null,
          issueCount: 3,
          estimatedCost: null,
          totalCost: 0,
          createdAt: '2026-12-14T08:00:00Z',
          updatedAt: '2026-12-14T09:00:00Z',
          version: 1,
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });

    await fixture.whenStable();
    fixture.detectChanges();
    expect((component as unknown as { selectedTabIndex: () => number }).selectedTabIndex()).toBe(1);
  });

  it('removes stale job, displays conflict explanation, and refreshes both tabs on 409', async () => {
    const fixture = TestBed.createComponent(WorkbenchPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [sampleAvailable],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    await fixture.whenStable();

    component.acceptVisit(sampleAvailable);
    httpMock
      .expectOne('/api/job-cards/10/accept')
      .flush(
        { message: 'This job request has already been accepted by another technician.' },
        { status: 409, statusText: 'Conflict' },
      );

    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });

    await fixture.whenStable();
    fixture.detectChanges();
    const banner = (fixture.nativeElement as HTMLElement).querySelector('.tv-conflict-banner')?.textContent;
    expect(banner).toContain('already been accepted by another technician');
  });

  it('guards Accept Visit button against 3x rapid clicks while acceptance is in flight', async () => {
    const fixture = TestBed.createComponent(WorkbenchPageComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [sampleAvailable],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    await fixture.whenStable();

    component.acceptVisit(sampleAvailable);
    component.acceptVisit(sampleAvailable);
    component.acceptVisit(sampleAvailable);
    const acceptReq = httpMock.expectOne('/api/job-cards/10/accept');
    acceptReq.flush({ id: 10, jobNumber: 'TV-2026-0001', status: 'ACCEPTED' });
    httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
    httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
      items: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
    });
  });

  it('disables Start Travel on My Visits until threshold with live countdown and enables automatically when reached', async () => {
    vi.useFakeTimers();
    try {
      const baseNow = new Date('2026-12-23T06:00:00Z'); // 11:30 AM IST
      vi.setSystemTime(baseNow);

      const visitStart = '2026-12-23T08:30:00Z'; // 2:00 PM IST
      const visitEnd = '2026-12-23T10:30:00Z';
      const earliestDeparture = '2026-12-23T07:30:00Z'; // 1:00 PM IST (60m early)

      const fixture = TestBed.createComponent(WorkbenchPageComponent);
      const component = fixture.componentInstance;
      fixture.detectChanges();

      httpMock.expectOne((r) => r.url === '/api/job-cards/available').flush({
        items: [],
        page: 0,
        size: 20,
        totalElements: 0,
        totalPages: 0,
      });
      httpMock.expectOne((r) => r.url === '/api/job-cards').flush({
        items: [
          {
            id: 77,
            jobNumber: 'TV-2026-0077',
            deviceType: 'LAPTOP',
            deviceBrandModel: 'ThinkPad X1',
            status: 'ACCEPTED',
            expired: false,
            canStartTravel: false,
            earliestDepartureTime: earliestDeparture,
            area: 'Indiranagar',
            city: 'Bengaluru',
            visitStart,
            visitEnd,
            technician: {
              id: 2,
              displayName: 'Rohan Verma',
              staffReference: 'TV-TECH-0002',
              specialty: 'Laptops',
            },
            contactName: 'Ananya Sharma',
            customerPhone: null,
            issueCount: 1,
            estimatedCost: null,
            totalCost: 0,
            createdAt: '2026-12-22T10:00:00Z',
            updatedAt: '2026-12-22T10:00:00Z',
            version: 1,
          },
        ],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
      });
      component['selectedTabIndex'].set(1);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(100);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const startBtn = host.querySelector<HTMLButtonElement>(
        '[data-testid="workbench-start-travel-btn"]',
      )!;
      expect(startBtn).not.toBeNull();
      expect(startBtn.disabled).toBe(true);
      const noticeText =
        host.querySelector('[data-testid="departure-gate-notice"]')?.textContent ?? '';
      expect(noticeText).toContain('You can start travelling at 1:00 PM, 60');
      expect(noticeText).toContain('minutes before your scheduled visit.');
      expect(host.querySelector('[data-testid="departure-countdown"]')?.textContent).toContain(
        'Available in 1 hour 30 minutes',
      );

      // Advance clock across threshold (90 minutes -> 1:00 PM IST)
      vi.advanceTimersByTime(90 * 60 * 1000);
      fixture.detectChanges();
      expect(startBtn.disabled).toBe(false);
      expect(host.querySelector('[data-testid="departure-gate-notice"]')).toBeNull();

      startBtn.click();
      const statusReq = httpMock.expectOne('/api/job-cards/77/status');
      expect(statusReq.request.body).toEqual({ status: 'ON_THE_WAY', version: 1 });
      statusReq.flush({ id: 77, jobNumber: 'TV-2026-0077', status: 'ON_THE_WAY', version: 2 });
      httpMock
        .expectOne((r) => r.url === '/api/job-cards')
        .flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    } finally {
      vi.useRealTimers();
    }
  });
});
