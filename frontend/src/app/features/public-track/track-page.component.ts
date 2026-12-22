import { RatingComponent } from '../../shared/components/reviews/rating.component';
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
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatDividerModule } from '@angular/material/divider';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { RouterLink } from '@angular/router';
import { filter, interval } from 'rxjs';
import { JobStatus, PublicTrackResponse } from '../../core/models';
import { AuthService, NotificationService, PublicBookingApiService } from '../../core/services';
import {
  ConfirmDialogComponent,
  ConfirmDialogData,
  ConfirmDialogResult,
  StatusBadgeComponent,
  TimelineCardComponent,
} from '../../shared/components';
import {
  DeviceLabelPipe,
  InrPipe,
  IssueCategoryLabelPipe,
  ShopDateTimePipe,
  ShopWindowPipe,
} from '../../shared/pipes/shop-format.pipes';

@Component({
  selector: 'app-track-page',
  standalone: true,
  imports: [
    RatingComponent,
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    MatIconModule,
    MatDividerModule,
    StatusBadgeComponent,
    TimelineCardComponent,
    InrPipe,
    ShopDateTimePipe,
    ShopWindowPipe,
    DeviceLabelPipe,
    IssueCategoryLabelPipe,
  ],
  templateUrl: './track-page.component.html',
  styleUrls: ['./track-page.component.scss', './visit-progress.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TrackPageComponent implements OnInit {
  protected readonly authService = inject(AuthService);
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly bookingApi = inject(PublicBookingApiService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);
  private readonly destroyRef = inject(DestroyRef);
  private readonly doc = inject(DOCUMENT);

  protected readonly hideTrackingCode = signal<boolean>(true);
  protected readonly loading = signal<boolean>(false);
  protected readonly cancelling = signal<boolean>(false);
  protected readonly trackResult = signal<PublicTrackResponse | null>(null);
  protected readonly milestones = ['Requested', 'Confirmed', 'On the way', 'At home', 'Finished'];
  protected readonly currentStage = computed(() => {
    const stages: Record<JobStatus, number> = {
      OPEN: 0,
      ACCEPTED: 1,
      ON_THE_WAY: 2,
      ON_SITE: 3,
      IN_REPAIR: 3,
      WAITING_FOR_PARTS: 3,
      COMPLETED: 4,
      CANCELLED: -1,
      UNRESOLVED: -1,
    };
    const job = this.trackResult();
    return job ? stages[job.status] : -1;
  });
  protected readonly lookupError = signal<string | null>(null);

  private activeCredentials: { jobNumber: string; trackingCode: string } | null = null;

  readonly trackForm = this.fb.group({
    jobNumber: this.fb.control('', [Validators.required, Validators.maxLength(20)]),
    trackingCode: this.fb.control('', [Validators.required, Validators.maxLength(100)]),
  });

  protected readonly needsFollowUp = computed(() => {
    const res = this.trackResult();
    if (!res) {
      return false;
    }
    return (
      res.status === 'UNRESOLVED' || res.issues.some((issue) => issue.outcome === 'UNRESOLVED')
    );
  });

  protected readonly canAttemptCancel = computed(() => Boolean(this.trackResult()?.canCancel));

  protected readonly travelStarted = computed(() => {
    const job = this.trackResult();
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
    const handoff = this.bookingApi.consumePendingTrackingHandoff();
    if (handoff) {
      this.trackForm.setValue({
        jobNumber: handoff.jobNumber,
        trackingCode: handoff.trackingCode,
      });
      this.fetchTracking(handoff.jobNumber, handoff.trackingCode, false);
    }

    // Poll every 30s only while visible and tracking an active non-terminal job.
    interval(30000)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        filter(() => this.doc?.visibilityState === 'visible'),
        filter(() => {
          const status = this.trackResult()?.status;
          return (
            this.activeCredentials !== null &&
            status !== undefined &&
            status !== 'COMPLETED' &&
            status !== 'UNRESOLVED' &&
            status !== 'CANCELLED'
          );
        }),
      )
      .subscribe(() => {
        if (this.activeCredentials) {
          this.fetchTracking(
            this.activeCredentials.jobNumber,
            this.activeCredentials.trackingCode,
            true,
          );
        }
      });
  }

  onLookupSubmit(): void {
    if (this.trackForm.invalid || this.loading()) {
      this.trackForm.markAllAsTouched();
      return;
    }
    const raw = this.trackForm.getRawValue();
    this.fetchTracking(raw.jobNumber.trim().toUpperCase(), raw.trackingCode.trim(), false);
  }

  onManualRefresh(): void {
    if (!this.activeCredentials || this.loading()) {
      return;
    }
    this.fetchTracking(
      this.activeCredentials.jobNumber,
      this.activeCredentials.trackingCode,
      false,
    );
  }

  async copyApprovalOtp(otp: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(otp);
      this.notifications.success('Approval OTP copied.');
    } catch {
      this.notifications.info('Copy the 6-digit OTP manually.');
    }
  }

  onRequestCancel(): void {
    const current = this.trackResult();
    if (
      !current ||
      !this.activeCredentials ||
      this.cancelling() ||
      this.dialog.openDialogs.length > 0
    ) {
      return;
    }
    const dialogData: ConfirmDialogData = {
      title: `Cancel Booking ${current.jobNumber}`,
      message:
        'You may cancel your visit before the technician departs. Please tell us why you are cancelling.',
      confirmLabel: 'Cancel Visit',
      cancelLabel: 'Keep Booking',
      requireReason: true,
      reasonLabel: 'Cancellation Reason',
      reasonPlaceholder: 'e.g. Need to reschedule or issue resolved',
      destructive: true,
    };

    this.dialog
      .open<ConfirmDialogComponent, ConfirmDialogData, ConfirmDialogResult>(
        ConfirmDialogComponent,
        {
          data: dialogData,
        },
      )
      .afterClosed()
      .subscribe((result) => {
        if (!result?.confirmed || !result.reason || !this.activeCredentials || this.cancelling()) {
          return;
        }
        this.cancelling.set(true);
        this.bookingApi
          .cancelBooking(this.activeCredentials.jobNumber, this.activeCredentials.trackingCode, {
            reason: result.reason,
          })
          .subscribe({
            next: (updated) => {
              this.cancelling.set(false);
              this.trackResult.set(updated);
              this.notifications.success(`Booking ${updated.jobNumber} has been cancelled.`);
            },
            error: (err) => {
              this.cancelling.set(false);
              this.lookupError.set(this.notifications.extractErrorMessage(err));
            },
          });
      });
  }

  private fetchTracking(jobNumber: string, trackingCode: string, silentBackground: boolean): void {
    if (!silentBackground) {
      this.loading.set(true);
      this.lookupError.set(null);
    }

    this.bookingApi.trackBooking(jobNumber, trackingCode, silentBackground).subscribe({
      next: (data) => {
        this.loading.set(false);
        this.lookupError.set(null);
        this.activeCredentials = { jobNumber, trackingCode };
        this.trackResult.set(data);
      },
      error: (err) => {
        this.loading.set(false);
        if (!silentBackground) {
          this.trackResult.set(null);
          this.activeCredentials = null;
          this.lookupError.set(this.notifications.extractErrorMessage(err));
        }
      },
    });
  }
}
