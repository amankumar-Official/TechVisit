import { PhotoGalleryComponent } from '../../shared/components/photos/photo-gallery.component';
import { RatingComponent } from '../../shared/components/reviews/rating.component';
import { ReviewEditorComponent } from '../../shared/components/reviews/review-editor.component';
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
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { filter, interval } from 'rxjs';
import { RescheduleBookingDialogComponent, RescheduleBookingDialogData } from './reschedule-booking-dialog.component';
import { PaymentMethod, PublicTrackResponse } from '../../core/models';
import {
  AuthService,
  CustomerBookingApiService,
  NotificationService,
  PublicBookingApiService,
} from '../../core/services';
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
  selector: 'app-my-requests-page',
  standalone: true,
  imports: [
    PhotoGalleryComponent,
    RatingComponent,
    ReviewEditorComponent,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatIconModule,
    MatDividerModule,
    MatFormFieldModule,
    MatInputModule,
    MatRadioModule,
    ReactiveFormsModule,
    StatusBadgeComponent,
    TimelineCardComponent,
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
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly customerApi = inject(CustomerBookingApiService);
  private readonly publicBookingApi = inject(PublicBookingApiService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly doc = inject(DOCUMENT);

  protected readonly bookings = signal<PublicTrackResponse[]>([]);
  protected readonly selectedJobNumber = signal<string | null>(null);
  protected readonly loading = signal<boolean>(false);
  protected readonly cancelling = signal<boolean>(false);
  protected readonly paymentSubmitting = signal<boolean>(false);
  protected readonly loadError = signal<string | null>(null);

  protected readonly paymentMethods: ReadonlyArray<{
    readonly value: PaymentMethod;
    readonly label: string;
    readonly hint: string;
  }> = [
    { value: 'UPI', label: 'UPI (GPay / PhonePe / Paytm)', hint: 'UPI ID: techvisit.shop@upi' },
    { value: 'CARD', label: 'Debit / Credit Card', hint: 'Instant card settlement' },
    { value: 'NET_BANKING', label: 'Net Banking', hint: 'Online bank transfer' },
    { value: 'CASH', label: 'Cash to Technician', hint: 'Confirm cash handed at visit' },
  ];

  readonly paymentForm = this.fb.group({
    paymentMethod: this.fb.control<PaymentMethod>('UPI', [Validators.required]),
    paymentReference: this.fb.control('', [Validators.maxLength(80)]),
  });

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
    return (
      job.status === 'UNRESOLVED' || job.issues.some((issue) => issue.outcome === 'UNRESOLVED')
    );
  });

  protected readonly canAttemptCancel = computed(() => Boolean(this.selectedJob()?.canCancel));

  protected readonly canShowPaymentOptions = computed(() => {
    const job = this.selectedJob();
    if (!job) {
      return false;
    }
    return (
      (job.status === 'COMPLETED' || job.status === 'UNRESOLVED') &&
      job.estimateApprovedAt !== null &&
      job.balanceDue > 0
    );
  });

  protected readonly isPaidInFull = computed(() => {
    const job = this.selectedJob();
    if (!job) {
      return false;
    }
    return (
      (job.status === 'COMPLETED' || job.status === 'UNRESOLVED') &&
      job.estimateApprovedAt !== null &&
      job.totalCost > 0 &&
      job.balanceDue <= 0
    );
  });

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

  async copyCredential(value: string, label: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(value);
      this.notifications.success(`${label} copied.`);
    } catch {
      this.notifications.info(`Copy the ${label.toLowerCase()} manually.`);
    }
  }

  openPublicTracker(jobNumber: string, trackingCode: string): void {
    this.publicBookingApi.setPendingTrackingHandoff(jobNumber, trackingCode);
    void this.router.navigate(['/track']);
  }

  openRescheduleDialog(job: PublicTrackResponse): void {
    if (this.dialog.openDialogs.length > 0 || !job.expired) {
      return;
    }
    const dialogRef = this.dialog.open<
      RescheduleBookingDialogComponent,
      RescheduleBookingDialogData,
      PublicTrackResponse | null
    >(RescheduleBookingDialogComponent, {
      data: {
        jobNumber: job.jobNumber,
        deviceBrandModel: job.deviceBrandModel,
        visitStart: job.visitStart,
        visitEnd: job.visitEnd,
        version: job.version ?? null,
      },
    });

    dialogRef.afterClosed().subscribe((updated) => {
      if (!updated) {
        return;
      }
      this.bookings.update((current) =>
        current.map((item) => (item.jobNumber === updated.jobNumber ? updated : item)),
      );
      this.notifications.success(`Booking ${updated.jobNumber} rescheduled.`);
      this.loadBookings(true);
    });
  }

  submitCustomerPayment(): void {
    const job = this.selectedJob();
    if (!job || this.paymentSubmitting() || !this.canShowPaymentOptions()) {
      return;
    }
    if (this.paymentForm.invalid) {
      this.paymentForm.markAllAsTouched();
      return;
    }
    const raw = this.paymentForm.getRawValue();
    this.paymentSubmitting.set(true);
    this.customerApi
      .payMyBooking(job.jobNumber, {
        paymentMethod: raw.paymentMethod,
        paymentReference: raw.paymentMethod === 'CASH' ? null : raw.paymentReference.trim() || null,
      })
      .subscribe({
        next: (updated) => {
          this.paymentSubmitting.set(false);
          this.paymentForm.reset({ paymentMethod: 'UPI', paymentReference: '' });
          this.bookings.update((current) =>
            current.map((item) => (item.jobNumber === updated.jobNumber ? updated : item)),
          );
          this.notifications.success(`Payment recorded for ${updated.jobNumber}.`);
        },
        error: () => {
          this.paymentSubmitting.set(false);
        },
      });
  }

  onCancelSelected(): void {
    const job = this.selectedJob();
    if (!job || this.cancelling() || this.dialog.openDialogs.length > 0) {
      return;
    }
    const dialogRef = this.dialog.open<
      ConfirmDialogComponent,
      ConfirmDialogData,
      ConfirmDialogResult
    >(ConfirmDialogComponent, {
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
    });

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
