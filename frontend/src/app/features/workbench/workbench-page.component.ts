import { PhotoGalleryComponent } from '../../shared/components/photos/photo-gallery.component';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTabsModule } from '@angular/material/tabs';
import { RouterLink } from '@angular/router';
import { fromEvent, interval } from 'rxjs';
import {
  AvailableJobCardDto,
  DEVICE_TYPE_OPTIONS,
  DeviceType,
  JOB_STATUS_LABELS,
  JobStatus,
  JobSummaryDto,
} from '../../core/models';
import { JobCardApiService, NotificationService } from '../../core/services';
import {
  DepartureNoticeComponent,
  StatusBadgeComponent,
  computeDepartureGate,
} from '../../shared/components';
import {
  DeviceLabelPipe,
  InrPipe,
  IssueCategoryLabelPipe,
  ShopWindowPipe,
} from '../../shared/pipes/shop-format.pipes';

@Component({
  selector: 'app-workbench-page',
  standalone: true,
  imports: [
    PhotoGalleryComponent,
    ReactiveFormsModule,
    RouterLink,
    MatTabsModule,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatIconModule,
    MatPaginatorModule,
    DepartureNoticeComponent,
    StatusBadgeComponent,
    DeviceLabelPipe,
    IssueCategoryLabelPipe,
    ShopWindowPipe,
    InrPipe,
  ],
  templateUrl: './workbench-page.component.html',
  styleUrl: './workbench-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorkbenchPageComponent implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly jobCardApi = inject(JobCardApiService);
  private readonly notifications = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly deviceTypes = DEVICE_TYPE_OPTIONS;
  protected readonly visitStatuses: ReadonlyArray<{ value: JobStatus; label: string }> = (
    Object.keys(JOB_STATUS_LABELS) as JobStatus[]
  )
    .filter((s) => s !== 'OPEN')
    .map((value) => ({ value, label: JOB_STATUS_LABELS[value] }));

  protected readonly selectedTabIndex = signal<number>(0);
  protected readonly conflictBanner = signal<string | null>(null);
  protected readonly acceptingJobId = signal<number | null>(null);
  protected readonly startingVisitId = signal<number | null>(null);
  protected readonly recentlyAcceptedId = signal<number | null>(null);
  protected readonly nowMs = signal<number>(Date.now());

  protected readonly availableJobs = signal<AvailableJobCardDto[]>([]);
  protected readonly availableTotal = signal<number>(0);
  protected readonly availablePage = signal<number>(0);
  protected readonly availableSize = signal<number>(20);

  protected readonly myVisits = signal<JobSummaryDto[]>([]);
  protected readonly myVisitsTotal = signal<number>(0);
  protected readonly myVisitsPage = signal<number>(0);
  protected readonly myVisitsSize = signal<number>(20);

  readonly availableFilterForm = this.fb.group({
    area: this.fb.control(''),
    deviceType: this.fb.control<DeviceType | ''>(''),
  });

  readonly myVisitsFilterForm = this.fb.group({
    status: this.fb.control<JobStatus | ''>(''),
    search: this.fb.control(''),
  });

  ngOnInit(): void {
    this.loadAvailable(false);
    this.loadMyVisits(false);

    interval(1000)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        this.nowMs.set(Date.now());
      });

    if (typeof window !== 'undefined') {
      fromEvent(window, 'focus')
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe(() => {
          this.loadAvailable(true);
          this.loadMyVisits(true);
        });
    }
  }

  applyAvailableFilters(): void {
    this.availablePage.set(0);
    this.loadAvailable(false);
  }

  clearAvailableFilters(): void {
    this.availableFilterForm.reset({ area: '', deviceType: '' });
    this.availablePage.set(0);
    this.loadAvailable(false);
  }

  onAvailablePageChange(event: PageEvent): void {
    this.availablePage.set(event.pageIndex);
    this.availableSize.set(event.pageSize);
    this.loadAvailable(false);
  }

  applyMyVisitsFilters(): void {
    this.myVisitsPage.set(0);
    this.loadMyVisits(false);
  }

  onMyVisitsPageChange(event: PageEvent): void {
    this.myVisitsPage.set(event.pageIndex);
    this.myVisitsSize.set(event.pageSize);
    this.loadMyVisits(false);
  }

  protected canStartTravelNow(visit: JobSummaryDto): boolean {
    return computeDepartureGate(
      visit.status,
      visit.visitStart,
      visit.earliestDepartureTime,
      visit.canStartTravel,
      this.nowMs(),
    ).canStartNow;
  }

  startTravel(visit: JobSummaryDto): void {
    if (this.startingVisitId() !== null || !this.canStartTravelNow(visit)) {
      return;
    }
    this.conflictBanner.set(null);
    this.startingVisitId.set(visit.id);
    this.jobCardApi
      .updateStatus(visit.id, {
        status: 'ON_THE_WAY',
        version: visit.version,
      })
      .subscribe({
        next: (updated) => {
          this.startingVisitId.set(null);
          this.myVisits.update((list) =>
            list.map((item) =>
              item.id === updated.id
                ? {
                    ...item,
                    status: updated.status,
                    canStartTravel: updated.canStartTravel,
                    earliestDepartureTime: updated.earliestDepartureTime,
                    version: updated.version,
                  }
                : item,
            ),
          );
          this.notifications.success(`Visit ${updated.jobNumber} updated to ON_THE_WAY.`);
          this.loadMyVisits(true);
        },
        error: () => {
          this.startingVisitId.set(null);
          this.loadMyVisits(true);
        },
      });
  }

  refreshAll(): void {
    this.conflictBanner.set(null);
    this.loadAvailable(false);
    this.loadMyVisits(false);
  }

  acceptVisit(job: AvailableJobCardDto): void {
    if (this.acceptingJobId() !== null) {
      return;
    }
    this.conflictBanner.set(null);
    this.acceptingJobId.set(job.id);

    this.jobCardApi.accept(job.id, { version: job.version }).subscribe({
      next: (accepted) => {
        this.acceptingJobId.set(null);
        this.availableJobs.update((list) => list.filter((item) => item.id !== job.id));
        this.recentlyAcceptedId.set(accepted.id);
        this.notifications.success(`Visit ${accepted.jobNumber} confirmed and added to My visits.`);
        this.loadAvailable(true);
        this.loadMyVisits(true);
        this.selectedTabIndex.set(1);
      },
      error: (err) => {
        this.acceptingJobId.set(null);
        if (err?.status === 409) {
          const message = this.notifications.extractErrorMessage(
            err,
            'This request is no longer available or overlaps an existing visit.',
          );
          this.availableJobs.update((list) => list.filter((item) => item.id !== job.id));
          this.conflictBanner.set(message);
          this.loadAvailable(true);
          this.loadMyVisits(true);
        }
      },
    });
  }

  private loadAvailable(silent: boolean): void {
    const raw = this.availableFilterForm.getRawValue();
    this.jobCardApi
      .getAvailable(
        {
          area: raw.area,
          deviceType: raw.deviceType,
          page: this.availablePage(),
          size: this.availableSize(),
        },
        silent,
      )
      .subscribe({
        next: (page) => {
          this.availableJobs.set(page.items);
          this.availableTotal.set(page.totalElements);
        },
        error: () => {
          // Handled cleanly by errorInterceptor
        },
      });
  }

  private loadMyVisits(silent: boolean): void {
    const raw = this.myVisitsFilterForm.getRawValue();
    this.jobCardApi
      .list(
        {
          status: raw.status,
          search: raw.search,
          page: this.myVisitsPage(),
          size: this.myVisitsSize(),
        },
        silent,
      )
      .subscribe({
        next: (page) => {
          this.myVisits.set(page.items);
          this.myVisitsTotal.set(page.totalElements);
        },
        error: () => {
          // Handled cleanly by errorInterceptor
        },
      });
  }
}
