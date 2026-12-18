import { DOCUMENT } from '@angular/common';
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
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { filter, interval } from 'rxjs';
import { PublicTrackResponse } from '../../core/models';
import {
  AuthService,
  CustomerBookingApiService,
  NotificationService,
} from '../../core/services';
import {
  ConfirmDialogComponent,
  ConfirmDialogData,
  ConfirmDialogResult,
  StatusBadgeComponent,
} from '../../shared/components';
import {
  DeviceLabelPipe,
  InrPipe,
  IssueCategoryLabelPipe,
  ShopDateTimePipe,
  ShopWindowPipe,
} from '../../shared/pipes/shop-format.pipes';

@Component({
  selector: 'app-my-requests-page',
  standalone: true,
  imports: [
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatDividerModule,
    StatusBadgeComponent,
    InrPipe,
    ShopDateTimePipe,
    ShopWindowPipe,
    DeviceLabelPipe,
    IssueCategoryLabelPipe,
  ],
  templateUrl: './my-requests-page.component.html',
  styleUrl: './my-requests-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MyRequestsPageComponent implements OnInit {
  protected readonly authService = inject(AuthService);
  private readonly customerApi = inject(CustomerBookingApiService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);
  private readonly destroyRef = inject(DestroyRef);
  private readonly doc = inject(DOCUMENT);

  protected readonly bookings = signal<PublicTrackResponse[]>([]);
  protected readonly selectedJobNumber = signal<string | null>(null);
  protected readonly loading = signal<boolean>(false);
  protected readonly cancelling = signal<boolean>(false);
  protected readonly loadError = signal<string | null>(null);

  protected readonly selectedJob = computed<PublicTrackResponse | null>(() => {
    const list = this.bookings();
    if (list.length === 0) {
      return null;
    }
    const chosen = this.selectedJobNumber();
    return list.find((item) => item.jobNumber === chosen) ?? list[0];
  });

  protected readonly needsFollowUp = computed(() => {
    const job = this.selectedJob();
    if (!job) {
      return false;
    }
    return job.status === 'UNRESOLVED' || job.issues.some((issue) => issue.outcome === 'UNRESOLVED');
  });

  protected readonly canAttemptCancel = computed(() => Boolean(this.selectedJob()?.canCancel));

  protected readonly travelStarted = computed(() => {
    const job = this.selectedJob();
    if (!job) {
      return false;
    }
    return (
      (job.status === 'ACCEPTED' && !job.canCancel) ||
      job.status === 'ON_THE_WAY' ||
      job.status === 'ON_SITE' ||
      job.status === 'IN_REPAIR' ||
      job.status === 'WAITING_FOR_PARTS'
    );
  });

  ngOnInit(): void {
    this.loadBookings(false);

    interval(30_000)
      .pipe(
        filter(() => this.doc.visibilityState === 'visible'),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => {
        this.loadBookings(true);
      });
  }

  selectBooking(jobNumber: string): void {
    this.selectedJobNumber.set(jobNumber);
  }

  refreshNow(): void {
    if (this.loading()) {
      return;
    }
    this.loadBookings(false);
  }

  onCancelSelected(): void {
    const job = this.selectedJob();
    if (!job || this.cancelling() || this.dialog.openDialogs.length > 0) {
      return;
    }
    const dialogRef = this.dialog.open<ConfirmDialogComponent, ConfirmDialogData, ConfirmDialogResult>(
      ConfirmDialogComponent,
      {
        data: {
          title: `Cancel Booking ${job.jobNumber}?`,
          message:
            'Bookings can be cancelled before technician departure. Please share the reason for cancellation.',
          confirmLabel: 'Cancel Visit',
          cancelLabel: 'Keep Booking',
          requireReason: true,
          reasonLabel: 'Reason for cancellation',
          reasonPlaceholder: 'e.g. Schedule changed or issue already resolved',
          destructive: true,
        },
      },
    );

    dialogRef.afterClosed().subscribe((result) => {
      if (!result?.confirmed || !result.reason || this.cancelling()) {
        return;
      }
      this.cancelling.set(true);
      this.customerApi.cancelMyBooking(job.jobNumber, { reason: result.reason }).subscribe({
        next: (updated) => {
          this.cancelling.set(false);
          this.bookings.update((current) =>
            current.map((item) => (item.jobNumber === updated.jobNumber ? updated : item)),
          );
          this.notifications.success(`Booking ${updated.jobNumber} was cancelled.`);
        },
        error: () => {
          this.cancelling.set(false);
          // Handled cleanly by interceptor snackbar
        },
      });
    });
  }

  private loadBookings(silent: boolean): void {
    if (!silent) {
      this.loading.set(true);
    }
    this.loadError.set(null);
    this.customerApi.listMyBookings(silent).subscribe({
      next: (list) => {
        this.loading.set(false);
        this.bookings.set(list);
        if (list.length > 0) {
          const current = this.selectedJobNumber();
          if (!current || !list.some((item) => item.jobNumber === current)) {
            this.selectedJobNumber.set(list[0].jobNumber);
          }
        } else {
          this.selectedJobNumber.set(null);
        }
      },
      error: (err) => {
        this.loading.set(false);
        if (!silent) {
          this.loadError.set(
            this.notifications.extractErrorMessage(err, 'Could not load your repair requests.'),
          );
        }
      },
    });
  }
}
