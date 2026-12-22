import { RatingComponent } from '../../shared/components/reviews/rating.component';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import {
  DashboardSummaryResponse,
  JOB_STATUS_LABELS,
  JobStatus,
  JobSummaryDto,
  TechnicianSummaryDto,
} from '../../core/models';
import { AdminApiService, JobCardApiService, NotificationService } from '../../core/services';
import { StatusBadgeComponent } from '../../shared/components';
import { DeviceLabelPipe, InrPipe, ShopWindowPipe } from '../../shared/pipes/shop-format.pipes';
import { CreateTechnicianDialogComponent } from './create-technician-dialog.component';

@Component({
  selector: 'app-dashboard-page',
  standalone: true,
  imports: [
    RatingComponent,
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatIconModule,
    MatTableModule,
    MatPaginatorModule,
    StatusBadgeComponent,
    DeviceLabelPipe,
    ShopWindowPipe,
    InrPipe,
  ],
  templateUrl: './dashboard-page.component.html',
  styleUrl: './dashboard-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardPageComponent implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly jobCardApi = inject(JobCardApiService);
  private readonly adminApi = inject(AdminApiService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);

  protected readonly displayedColumns = [
    'jobNumber',
    'device',
    'contact',
    'location',
    'window',
    'technician',
    'status',
    'totalCost',
    'actions',
  ];

  protected readonly statusOptions: ReadonlyArray<{ value: JobStatus; label: string }> = (
    Object.keys(JOB_STATUS_LABELS) as JobStatus[]
  ).map((value) => ({ value, label: JOB_STATUS_LABELS[value] }));

  protected readonly summary = signal<DashboardSummaryResponse | null>(null);
  protected readonly jobs = signal<JobSummaryDto[]>([]);
  protected readonly technicians = signal<TechnicianSummaryDto[]>([]);
  protected readonly togglingTechId = signal<number | null>(null);
  protected readonly totalElements = signal<number>(0);
  protected readonly pageIndex = signal<number>(0);
  protected readonly pageSize = signal<number>(20);
  protected readonly expiredFilterActive = signal<boolean>(false);

  readonly filterForm = this.fb.group({
    status: this.fb.control<JobStatus | ''>(''),
    search: this.fb.control(''),
  });

  ngOnInit(): void {
    this.loadSummary();
    this.loadJobs();
    this.loadTechnicians();
  }

  applyFilters(): void {
    if (this.filterForm.controls.status.value) {
      this.expiredFilterActive.set(false);
    }
    this.pageIndex.set(0);
    this.loadJobs();
  }

  toggleExpiredFilter(): void {
    const next = !this.expiredFilterActive();
    this.expiredFilterActive.set(next);
    if (next) {
      this.filterForm.controls.status.setValue('');
    }
    this.pageIndex.set(0);
    this.loadJobs();
  }

  clearFilters(): void {
    this.expiredFilterActive.set(false);
    this.filterForm.reset({ status: '', search: '' });
    this.pageIndex.set(0);
    this.loadJobs();
  }

  refreshAll(): void {
    this.loadSummary();
    this.loadJobs();
    this.loadTechnicians();
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.loadJobs();
  }

  openCreateTechnicianDialog(): void {
    if (this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<CreateTechnicianDialogComponent, unknown, TechnicianSummaryDto>(
        CreateTechnicianDialogComponent,
      )
      .afterClosed()
      .subscribe((created) => {
        if (created) {
          this.notifications.success(`Created technician account for ${created.fullName}.`);
          this.loadTechnicians();
        }
      });
  }

  toggleTechnicianActive(tech: TechnicianSummaryDto): void {
    if (this.togglingTechId() !== null) {
      return;
    }
    this.togglingTechId.set(tech.id);
    this.adminApi.updateTechnicianActive(tech.id, { active: !tech.active }).subscribe({
      next: (updated) => {
        this.togglingTechId.set(null);
        this.notifications.success(
          `${updated.fullName} is now ${updated.active ? 'active' : 'inactive'}.`,
        );
        this.loadTechnicians();
      },
      error: () => {
        this.togglingTechId.set(null);
        this.loadTechnicians();
      },
    });
  }

  private loadSummary(): void {
    this.adminApi.getDashboardSummary(true).subscribe({
      next: (data) => this.summary.set(data),
      error: () => {
        // Handled cleanly
      },
    });
  }

  private loadTechnicians(): void {
    this.adminApi.listTechnicians(true).subscribe({
      next: (list) => this.technicians.set(list),
      error: () => {
        // Handled cleanly
      },
    });
  }

  private loadJobs(): void {
    const raw = this.filterForm.getRawValue();
    this.jobCardApi
      .list({
        status: raw.status,
        expired: this.expiredFilterActive() ? true : null,
        search: raw.search,
        page: this.pageIndex(),
        size: this.pageSize(),
      })
      .subscribe({
        next: (page) => {
          this.jobs.set(page.items);
          this.totalElements.set(page.totalElements);
        },
        error: () => {
          // Handled cleanly
        },
      });
  }
}
