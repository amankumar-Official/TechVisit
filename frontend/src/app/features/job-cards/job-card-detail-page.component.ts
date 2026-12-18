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
import {
  FormControl,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MAT_DATE_LOCALE, provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatDialog } from '@angular/material/dialog';
import { MatDividerModule } from '@angular/material/divider';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  IssueOutcome,
  JobDetailIssueDto,
  JobDetailResponse,
  JobStatus,
  QuoteDecision,
  SlotOptionDto,
  SparePartResponse,
  TrackingCodeRotatedResponse,
} from '../../core/models';
import {
  AuthService,
  JobCardApiService,
  NotificationService,
  PublicBookingApiService,
  SparePartApiService,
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
import {
  addDaysToIsoDate,
  isoDateToLocalDate,
  localDateToIso,
  noContactLeakValidator,
  shopDateIsoString,
} from '../../shared/utils/formatters';

interface IssueControlPair {
  outcome: FormControl<'FIXED' | 'UNRESOLVED' | null>;
  resolution: FormControl<string>;
}

@Component({
  selector: 'app-job-card-detail-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatButtonModule,
    MatDatepickerModule,
    MatIconModule,
    MatDividerModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatCheckboxModule,
    MatRadioModule,
    StatusBadgeComponent,
    DeviceLabelPipe,
    IssueCategoryLabelPipe,
    ShopDateTimePipe,
    ShopWindowPipe,
    InrPipe,
  ],
  providers: [provideNativeDateAdapter(), { provide: MAT_DATE_LOCALE, useValue: 'en-IN' }],
  templateUrl: './job-card-detail-page.component.html',
  styleUrl: './job-card-detail-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class JobCardDetailPageComponent implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly jobCardApi = inject(JobCardApiService);
  private readonly sparePartApi = inject(SparePartApiService);
  private readonly publicBookingApi = inject(PublicBookingApiService);
  protected readonly authService = inject(AuthService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);
  private readonly destroyRef = inject(DestroyRef);

  readonly minDateIso = shopDateIsoString(new Date());
  protected readonly minDate = isoDateToLocalDate(this.minDateIso);

  protected readonly job = signal<JobDetailResponse | null>(null);
  protected readonly accessDeniedOrMissing = signal<string | null>(null);
  protected readonly spareParts = signal<SparePartResponse[]>([]);
  protected readonly sparePartsLoading = signal<boolean>(false);
  protected readonly sparePartsError = signal<string | null>(null);
  protected readonly availableSlots = signal<SlotOptionDto[]>([]);
  protected readonly slotsLoading = signal<boolean>(false);
  protected readonly slotsForDateIso = signal<string | null>(null);
  protected readonly rotatedTrackingCode = signal<TrackingCodeRotatedResponse | null>(null);
  protected readonly partActionError = signal<string | null>(null);
  protected readonly pendingRetryActive = signal<boolean>(false);
  protected readonly stageSubmitting = signal<boolean>(false);
  protected readonly quoteSubmitting = signal<boolean>(false);
  protected readonly partSubmitting = signal<boolean>(false);
  protected readonly laborSubmitting = signal<boolean>(false);
  protected readonly waitingPartsSubmitting = signal<boolean>(false);
  protected readonly revisitSubmitting = signal<boolean>(false);
  protected readonly closeSubmitting = signal<boolean>(false);
  protected readonly adminActionSubmitting = signal<boolean>(false);
  protected readonly detailLoading = signal<boolean>(false);
  protected readonly downloadingInvoice = signal<boolean>(false);
  protected readonly savingIssueId = signal<string | null>(null);

  private pendingPartRequestKey: string | null = null;
  private lastDeclinedRevision: { diagnosis: string; estimatedCost: number } | null = null;
  private sparePartsLoaded = false;
  private loadedJobId: number | null = null;
  private issueFormMap = new Map<string, IssueControlPair>();
  private readonly scheduleSlotRequests$ = new Subject<string>();
  private activeScheduleDateIso = this.minDateIso;

  protected readonly backRoute = computed(() => this.authService.defaultLandingRoute());

  protected readonly isTechActiveView = computed(() => {
    const current = this.job();
    return (
      this.authService.isTechnician() &&
      current !== null &&
      current.status !== 'COMPLETED' &&
      current.status !== 'UNRESOLVED' &&
      current.status !== 'CANCELLED'
    );
  });

  protected readonly isClosed = computed(() => {
    const status = this.job()?.status;
    return status === 'COMPLETED' || status === 'UNRESOLVED';
  });

  protected readonly canReleaseBeforeDeparture = computed(() => {
    const current = this.job();
    return current !== null && current.status === 'ACCEPTED' && current.firstDepartedAt === null;
  });

  protected readonly canAdminCancel = computed(() => {
    const current = this.job();
    return (
      this.authService.isAdmin() &&
      current !== null &&
      (current.status === 'OPEN' || (current.status === 'ACCEPTED' && current.firstDepartedAt === null))
    );
  });

  protected readonly canAdminReschedule = computed(() => {
    const current = this.job();
    return this.authService.isAdmin() && current !== null && current.status === 'OPEN';
  });

  protected readonly canTechQuote = computed(() => {
    const current = this.job();
    return (
      this.authService.isTechnician() &&
      current !== null &&
      (current.status === 'ON_SITE' || current.status === 'IN_REPAIR')
    );
  });

  protected readonly canTechRevisit = computed(() => {
    const current = this.job();
    return (
      this.authService.isTechnician() &&
      current !== null &&
      (current.status === 'WAITING_FOR_PARTS' ||
        (current.status === 'ACCEPTED' && current.firstDepartedAt !== null))
    );
  });

  protected readonly canTechClose = computed(() => {
    const current = this.job();
    return (
      this.authService.isTechnician() &&
      current !== null &&
      (current.status === 'ON_THE_WAY' ||
        current.status === 'ON_SITE' ||
        current.status === 'IN_REPAIR' ||
        current.status === 'WAITING_FOR_PARTS')
    );
  });

  protected readonly pendingIssueCount = computed(() => {
    const current = this.job();
    return current ? current.issues.filter((i) => i.outcome === 'PENDING').length : 0;
  });

  protected readonly unresolvedIssueCount = computed(() => {
    const current = this.job();
    return current ? current.issues.filter((i) => i.outcome === 'UNRESOLVED').length : 0;
  });

  protected readonly predictedCloseStatus = computed<JobStatus>(() => {
    const current = this.job();
    if (!current || current.status !== 'IN_REPAIR') {
      return 'UNRESOLVED';
    }
    return current.issues.every((i) => i.outcome === 'FIXED') ? 'COMPLETED' : 'UNRESOLVED';
  });

  readonly statusNoteForm = this.fb.group({
    note: this.fb.control('', [Validators.maxLength(1000)]),
    internalOnly: this.fb.control(false),
  });

  readonly quoteForm = this.fb.group({
    diagnosis: this.fb.control('', [Validators.required, Validators.maxLength(2000)]),
    estimatedCost: this.fb.control(0, [Validators.required, Validators.min(0)]),
    decision: this.fb.control<QuoteDecision>('APPROVED', [Validators.required]),
  });

  readonly partForm = this.fb.group({
    sparePartId: this.fb.control<number | null>(null, [Validators.required]),
    quantityUsed: this.fb.control(1, [Validators.required, Validators.min(1)]),
  });

  readonly laborForm = this.fb.group({
    laborCharge: this.fb.control(0, [Validators.required, Validators.min(0)]),
    note: this.fb.control('', [Validators.maxLength(1000)]),
    internalOnly: this.fb.control(false),
  });

  readonly waitingPartsForm = this.fb.group({
    note: this.fb.control('', [Validators.required, Validators.maxLength(1000)]),
    internalOnly: this.fb.control(false),
  });

  readonly scheduleForm = this.fb.group({
    visitDate: this.fb.control(addDaysToIsoDate(this.minDateIso, 1), [Validators.required]),
    visitStart: this.fb.control('', [Validators.required]),
    note: this.fb.control('', [Validators.maxLength(500), noContactLeakValidator()]),
  });

  readonly closeForm = this.fb.group({
    summary: this.fb.control('', [
      Validators.required,
      Validators.maxLength(2000),
      noContactLeakValidator(),
    ]),
  });

  ngOnInit(): void {
    this.partForm.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.pendingPartRequestKey = null;
      this.pendingRetryActive.set(false);
    });

    this.setupScheduleSlotStream();

    this.route.paramMap
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        map((params) => Number(params.get('id'))),
      )
      .subscribe((id) => {
        if (!Number.isFinite(id) || id <= 0) {
          this.accessDeniedOrMissing.set('Invalid job card identifier.');
          this.job.set(null);
          return;
        }
        this.loadDetail(id);
      });
  }

  refreshDetail(): void {
    const id = this.job()?.id;
    if (id && !this.detailLoading()) {
      this.loadDetail(id, true);
    }
  }

  refreshSpareParts(): void {
    if (!this.sparePartsLoading()) {
      this.loadSpareParts();
    }
  }

  onSparePartDropdownOpen(opened: boolean): void {
    if (opened && !this.sparePartsLoading() && (this.spareParts().length === 0 || this.sparePartsError())) {
      this.loadSpareParts();
    }
  }

  getIssueControls(issue: JobDetailIssueDto): IssueControlPair {
    let pair = this.issueFormMap.get(issue.issueId);
    if (!pair) {
      const initialOutcome =
        issue.outcome === 'FIXED' || issue.outcome === 'UNRESOLVED' ? issue.outcome : null;
      pair = {
        outcome: new FormControl<'FIXED' | 'UNRESOLVED' | null>(initialOutcome, {
          validators: [Validators.required],
        }),
        resolution: new FormControl<string>(issue.resolution ?? '', {
          nonNullable: true,
          validators: [Validators.maxLength(1000), noContactLeakValidator()],
        }),
      };
      this.issueFormMap.set(issue.issueId, pair);
    }
    return pair;
  }

  // --- Technician Actions ---

  advanceStage(targetStatus: JobStatus): void {
    const current = this.job();
    if (!current || this.stageSubmitting()) {
      return;
    }
    if (this.statusNoteForm.invalid) {
      this.statusNoteForm.markAllAsTouched();
      return;
    }
    const raw = this.statusNoteForm.getRawValue();
    this.stageSubmitting.set(true);
    this.jobCardApi
      .updateStatus(current.id, {
        status: targetStatus,
        note: raw.note.trim() || null,
        internalOnly: raw.internalOnly,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.stageSubmitting.set(false);
          this.statusNoteForm.reset({ note: '', internalOnly: false });
          this.applyUpdatedJob(updated);
          this.notifications.success(`Visit updated to ${updated.status}.`);
        },
        error: () => {
          this.stageSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  submitQuote(): void {
    const current = this.job();
    if (!current || this.quoteForm.invalid || this.quoteSubmitting()) {
      this.quoteForm.markAllAsTouched();
      return;
    }
    const raw = this.quoteForm.getRawValue();
    const cleanDiagnosis = raw.diagnosis.trim();
    const estimatedCost = Number(raw.estimatedCost);
    const transitionsFromOnSite = current.status === 'ON_SITE' && raw.decision === 'APPROVED';
    const isDuplicateDeclinedRevision =
      (current.status === 'IN_REPAIR' || current.estimateApprovedAt !== null) &&
      raw.decision === 'DECLINED' &&
      current.estimateDecision === 'APPROVED' &&
      this.lastDeclinedRevision?.diagnosis === cleanDiagnosis &&
      this.lastDeclinedRevision?.estimatedCost === estimatedCost;
    const isUnchanged =
      isDuplicateDeclinedRevision ||
      (!transitionsFromOnSite &&
        current.estimateDecision === raw.decision &&
        current.diagnosis === cleanDiagnosis &&
        current.estimatedCost !== null &&
        Number(current.estimatedCost) === estimatedCost);
    if (isUnchanged) {
      this.notifications.info('This quote decision is already saved.');
      return;
    }

    this.quoteSubmitting.set(true);
    this.jobCardApi
      .recordQuote(current.id, {
        diagnosis: cleanDiagnosis,
        estimatedCost,
        decision: raw.decision,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.quoteSubmitting.set(false);
          if (
            (current.status === 'IN_REPAIR' || current.estimateApprovedAt !== null) &&
            raw.decision === 'DECLINED' &&
            current.estimateDecision === 'APPROVED'
          ) {
            this.lastDeclinedRevision = { diagnosis: cleanDiagnosis, estimatedCost };
          } else {
            this.lastDeclinedRevision = null;
          }
          this.applyUpdatedJob(updated, { savedQuote: true });
          this.notifications.success(
            raw.decision === 'APPROVED'
              ? 'Customer approval recorded. Repair workspace is unlocked.'
              : 'Customer quote decline recorded.',
          );
        },
        error: () => {
          this.quoteSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  addPart(): void {
    const current = this.job();
    if (!current || this.partSubmitting() || this.partForm.invalid) {
      this.partForm.markAllAsTouched();
      return;
    }
    const raw = this.partForm.getRawValue();
    if (!raw.sparePartId) {
      return;
    }

    this.partActionError.set(null);
    if (!this.pendingPartRequestKey) {
      this.pendingPartRequestKey = this.generateUuid();
    }
    const keyForSubmit = this.pendingPartRequestKey;

    this.partSubmitting.set(true);
    this.jobCardApi
      .addPart(
        current.id,
        { sparePartId: raw.sparePartId, quantityUsed: Number(raw.quantityUsed) },
        keyForSubmit,
      )
      .subscribe({
        next: (updated) => {
          this.partSubmitting.set(false);
          this.pendingPartRequestKey = null;
          this.pendingRetryActive.set(false);
          this.partForm.reset({ sparePartId: null, quantityUsed: 1 }, { emitEvent: false });
          this.partForm.markAsPristine();
          this.partForm.markAsUntouched();
          this.applyUpdatedJob(updated);
          this.loadSpareParts();
          this.notifications.success('Spare part deducted and invoice total recalculated.');
        },
        error: (err) => {
          this.partSubmitting.set(false);
          // Keep pendingPartRequestKey for identical retry unless payload was rejected as 409 mismatch
          this.pendingRetryActive.set(true);
          this.partActionError.set(this.notifications.extractErrorMessage(err));
          this.loadSpareParts();
          this.loadDetail(current.id, false);
        },
      });
  }

  updateLaborCharge(): void {
    const current = this.job();
    if (!current || this.laborSubmitting() || this.laborForm.invalid) {
      this.laborForm.markAllAsTouched();
      return;
    }
    const raw = this.laborForm.getRawValue();
    this.laborSubmitting.set(true);
    this.jobCardApi
      .updateStatus(current.id, {
        status: 'IN_REPAIR',
        laborCharge: Number(raw.laborCharge),
        note: raw.note.trim() || null,
        internalOnly: raw.internalOnly,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.laborSubmitting.set(false);
          this.laborForm.patchValue({ note: '', internalOnly: false });
          this.applyUpdatedJob(updated, { savedLabor: true });
          this.notifications.success('Labor charge updated and total recalculated.');
        },
        error: () => {
          this.laborSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  saveIssueOutcome(issue: JobDetailIssueDto): void {
    const current = this.job();
    if (!current || this.savingIssueId() !== null) {
      return;
    }
    const controls = this.getIssueControls(issue);
    const outcome = controls.outcome.value;
    const resolution = controls.resolution.value.trim();

    if (outcome !== 'FIXED' && outcome !== 'UNRESOLVED') {
      controls.outcome.setErrors({ required: true });
      controls.outcome.markAsTouched();
      return;
    }
    if (outcome === 'UNRESOLVED' && !resolution) {
      controls.resolution.setErrors({ reasonRequired: true });
      controls.resolution.markAsTouched();
      return;
    }
    if (controls.resolution.invalid) {
      controls.resolution.markAsTouched();
      return;
    }

    this.savingIssueId.set(issue.issueId);
    this.jobCardApi
      .updateIssueOutcome(current.id, issue.issueId, {
        outcome,
        resolution: resolution || null,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.savingIssueId.set(null);
          this.applyUpdatedJob(updated, { savedIssueId: issue.issueId });
          this.notifications.success(`Saved outcome (${outcome}) for issue.`);
        },
        error: () => {
          this.savingIssueId.set(null);
          this.refreshDetail();
        },
      });
  }

  moveToWaitingForParts(): void {
    const current = this.job();
    if (!current || this.waitingPartsSubmitting() || this.waitingPartsForm.invalid) {
      this.waitingPartsForm.markAllAsTouched();
      return;
    }
    const raw = this.waitingPartsForm.getRawValue();
    this.waitingPartsSubmitting.set(true);
    this.jobCardApi
      .updateStatus(current.id, {
        status: 'WAITING_FOR_PARTS',
        note: raw.note.trim(),
        internalOnly: raw.internalOnly,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.waitingPartsSubmitting.set(false);
          this.waitingPartsForm.reset({ note: '', internalOnly: false });
          this.applyUpdatedJob(updated);
          this.notifications.success('Job paused while waiting for spare parts.');
        },
        error: () => {
          this.waitingPartsSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  onScheduleDateChange(dateIso: string): void {
    this.scheduleForm.controls.visitStart.setValue('');
    this.availableSlots.set([]);
    this.slotsForDateIso.set(null);
    if (dateIso) {
      this.loadSlots(dateIso);
    }
  }

  onMaterialScheduleDateChange(date: Date | null): void {
    const iso = localDateToIso(date);
    if (!iso) {
      return;
    }
    this.scheduleForm.controls.visitDate.setValue(iso);
    this.onScheduleDateChange(iso);
  }

  selectedScheduleDate(): Date | null {
    return isoDateToLocalDate(this.scheduleForm.controls.visitDate.value);
  }

  submitRevisit(): void {
    const current = this.job();
    if (
      !current ||
      this.revisitSubmitting() ||
      this.slotsLoading() ||
      !this.scheduleForm.controls.visitStart.value ||
      this.scheduleForm.invalid
    ) {
      this.scheduleForm.markAllAsTouched();
      return;
    }
    const raw = this.scheduleForm.getRawValue();
    if (!this.isSelectedSlotValidForScheduleDate(raw.visitDate, raw.visitStart)) {
      this.scheduleForm.controls.visitStart.setValue('');
      this.scheduleForm.controls.visitStart.setErrors({ slotDateMismatch: true });
      this.scheduleForm.markAllAsTouched();
      this.notifications.error('Selected return window does not match the chosen date.');
      return;
    }
    this.revisitSubmitting.set(true);
    this.jobCardApi
      .scheduleRevisit(current.id, {
        visitStart: raw.visitStart,
        note: raw.note.trim() || null,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.revisitSubmitting.set(false);
          this.scheduleForm.controls.note.setValue('');
          this.applyUpdatedJob(updated);
          this.notifications.success('Return visit scheduled and confirmed.');
        },
        error: () => {
          this.revisitSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  submitCloseJob(): void {
    const current = this.job();
    if (!current || this.closeSubmitting() || this.closeForm.invalid) {
      this.closeForm.markAllAsTouched();
      return;
    }
    if (current.status === 'IN_REPAIR' && this.pendingIssueCount() > 0) {
      this.notifications.error('Record FIXED or UNRESOLVED for every reported problem before closing.');
      return;
    }

    const summary = this.closeForm.controls.summary.value.trim();
    this.closeSubmitting.set(true);
    this.jobCardApi
      .close(current.id, { summary, version: current.version })
      .subscribe({
        next: (updated) => {
          this.closeSubmitting.set(false);
          this.closeForm.reset({ summary: '' });
          this.applyUpdatedJob(updated);
          this.notifications.success(
            updated.status === 'COMPLETED'
              ? `Job ${updated.jobNumber} closed as COMPLETED.`
              : `Job ${updated.jobNumber} closed as UNRESOLVED (follow-up needed).`,
          );
        },
        error: () => {
          this.closeSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  // --- Shared / Admin Actions ---

  releaseToQueue(): void {
    const current = this.job();
    if (!current || this.adminActionSubmitting() || this.dialog.openDialogs.length > 0) {
      return;
    }

    const dialogData: ConfirmDialogData = {
      title: `Release ${current.jobNumber} Back to Open Queue`,
      message:
        'Releasing clears the technician assignment and revokes private contact/address access so another technician can accept it.',
      confirmLabel: 'Release Visit',
      cancelLabel: 'Keep Visit',
      requireReason: true,
      reasonLabel: 'Reason for Release',
      reasonPlaceholder: 'e.g. Schedule conflict or reassigned coverage',
      destructive: true,
    };

    this.dialog
      .open<ConfirmDialogComponent, ConfirmDialogData, ConfirmDialogResult>(ConfirmDialogComponent, {
        data: dialogData,
      })
      .afterClosed()
      .subscribe((result) => {
        if (!result?.confirmed || !result.reason || this.adminActionSubmitting()) {
          return;
        }
        this.adminActionSubmitting.set(true);
        this.jobCardApi
          .release(current.id, { reason: result.reason, version: current.version })
          .subscribe({
            next: (res) => {
              this.adminActionSubmitting.set(false);
              this.notifications.success(`Job ${res.jobNumber} returned to the open queue.`);
              if (this.authService.isTechnician()) {
                void this.router.navigateByUrl('/workbench');
              } else {
                this.loadDetail(current.id);
              }
            },
            error: () => {
              this.adminActionSubmitting.set(false);
              this.loadDetail(current.id);
            },
          });
      });
  }

  cancelByAdmin(): void {
    const current = this.job();
    if (!current || this.adminActionSubmitting() || this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<ConfirmDialogComponent, ConfirmDialogData, ConfirmDialogResult>(ConfirmDialogComponent, {
        data: {
          title: `Cancel Job ${current.jobNumber}`,
          message: 'Cancel this visit prior to first technician departure.',
          confirmLabel: 'Cancel Job Card',
          cancelLabel: 'Keep Open',
          requireReason: true,
          reasonLabel: 'Cancellation Reason',
          destructive: true,
        },
      })
      .afterClosed()
      .subscribe((result) => {
        if (!result?.confirmed || !result.reason || this.adminActionSubmitting()) {
          return;
        }
        this.adminActionSubmitting.set(true);
        this.jobCardApi
          .cancelByAdmin(current.id, { reason: result.reason, version: current.version })
          .subscribe({
            next: (updated) => {
              this.adminActionSubmitting.set(false);
              this.applyUpdatedJob(updated);
              this.notifications.success(`Job ${updated.jobNumber} cancelled.`);
            },
            error: () => {
              this.adminActionSubmitting.set(false);
              this.refreshDetail();
            },
          });
      });
  }

  rescheduleOpenByAdmin(): void {
    const current = this.job();
    if (
      !current ||
      this.adminActionSubmitting() ||
      this.slotsLoading() ||
      !this.scheduleForm.controls.visitStart.value
    ) {
      this.scheduleForm.controls.visitStart.markAsTouched();
      if (!this.scheduleForm.controls.visitStart.value) {
        this.notifications.info('Select an available visit window before saving.');
      }
      return;
    }
    const raw = this.scheduleForm.getRawValue();
    if (!this.isSelectedSlotValidForScheduleDate(raw.visitDate, raw.visitStart)) {
      this.scheduleForm.controls.visitStart.setValue('');
      this.scheduleForm.controls.visitStart.setErrors({ slotDateMismatch: true });
      this.scheduleForm.markAllAsTouched();
      this.notifications.error('Selected visit window does not match the chosen date.');
      return;
    }
    this.adminActionSubmitting.set(true);
    this.jobCardApi
      .rescheduleByAdmin(current.id, {
        visitStart: raw.visitStart,
        version: current.version,
      })
      .subscribe({
        next: (updated) => {
          this.adminActionSubmitting.set(false);
          this.applyUpdatedJob(updated);
          this.notifications.success('Open visit window rescheduled.');
        },
        error: () => {
          this.adminActionSubmitting.set(false);
          this.refreshDetail();
        },
      });
  }

  rotateTrackingCode(): void {
    const current = this.job();
    if (!current || this.adminActionSubmitting() || this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<ConfirmDialogComponent, ConfirmDialogData, ConfirmDialogResult>(ConfirmDialogComponent, {
        data: {
          title: `Rotate Tracking Code for ${current.jobNumber}`,
          message:
            'Confirm customer identity before rotating. The previous tracking code will stop working immediately.',
          confirmLabel: 'Rotate Code',
          cancelLabel: 'Cancel',
        },
      })
      .afterClosed()
      .subscribe((result) => {
        if (!result?.confirmed || this.adminActionSubmitting()) {
          return;
        }
        this.adminActionSubmitting.set(true);
        this.jobCardApi.rotateTrackingCode(current.id).subscribe({
          next: (rotated) => {
            this.adminActionSubmitting.set(false);
            this.rotatedTrackingCode.set(rotated);
            this.notifications.success('New private tracking code generated.');
            this.loadDetail(current.id);
          },
          error: () => {
            this.adminActionSubmitting.set(false);
          },
        });
      });
  }

  async copyRotatedCode(code: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(code);
      this.notifications.success('New tracking code copied.');
    } catch {
      this.notifications.info('Copy the tracking code manually.');
    }
  }

  downloadInvoice(): void {
    const current = this.job();
    if (!current || this.downloadingInvoice()) {
      return;
    }
    this.downloadingInvoice.set(true);
    this.jobCardApi.downloadInvoice(current.id).subscribe({
      next: (response) => {
        this.downloadingInvoice.set(false);
        const blob = response.body;
        if (!blob) {
          this.notifications.error('Empty PDF response received.');
          return;
        }
        const disposition = response.headers.get('Content-Disposition') ?? '';
        const match = /filename="?([^"]+)"?/i.exec(disposition);
        const fileName = match?.[1] ?? `invoice-${current.jobNumber}.pdf`;

        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = fileName;
        anchor.click();
        URL.revokeObjectURL(url);
        this.notifications.success(`Downloaded ${fileName}.`);
      },
      error: () => {
        this.downloadingInvoice.set(false);
        // Error interceptor decodes Blob JSON errors cleanly
      },
    });
  }

  protected selectedPartLowStockWarning(partId: number | null): string | null {
    if (!partId) {
      return null;
    }
    const found = this.spareParts().find((p) => p.id === partId);
    if (!found) {
      return null;
    }
    if (found.stockQuantity === 0) {
      return 'Out of stock (0 available). Move job to Waiting For Parts or select another part.';
    }
    if (found.stockQuantity <= found.lowStockThreshold) {
      return `Low stock: only ${found.stockQuantity} remaining.`;
    }
    return null;
  }

  protected outcomeControlChanged(issue: JobDetailIssueDto, outcome: IssueOutcome | null): void {
    const controls = this.getIssueControls(issue);
    if (outcome === 'FIXED' || outcome === 'UNRESOLVED') {
      controls.outcome.setValue(outcome);
      controls.outcome.setErrors(null);
      controls.resolution.setErrors(null);
    }
  }

  private resetTransientJobState(): void {
    this.issueFormMap.clear();
    this.quoteForm.reset({ diagnosis: '', estimatedCost: 0, decision: 'APPROVED' });
    this.partForm.reset({ sparePartId: null, quantityUsed: 1 });
    this.laborForm.reset({ laborCharge: 0, note: '', internalOnly: false });
    this.waitingPartsForm.reset({ note: '', internalOnly: false });
    this.closeForm.reset({ summary: '' });
    this.statusNoteForm.reset({ note: '', internalOnly: false });
    this.rotatedTrackingCode.set(null);
    this.partActionError.set(null);
    this.pendingPartRequestKey = null;
    this.lastDeclinedRevision = null;
    this.pendingRetryActive.set(false);
    this.spareParts.set([]);
    this.sparePartsError.set(null);
    this.sparePartsLoaded = false;
    this.availableSlots.set([]);
    this.slotsForDateIso.set(null);
  }

  private loadDetail(id: number, forceReloadParts = false): void {
    if (this.loadedJobId !== id) {
      this.loadedJobId = id;
      this.resetTransientJobState();
    } else if (forceReloadParts) {
      this.sparePartsLoaded = false;
    }
    this.detailLoading.set(true);
    this.accessDeniedOrMissing.set(null);
    this.jobCardApi.getDetail(id).subscribe({
      next: (detail) => {
        this.detailLoading.set(false);
        this.applyUpdatedJob(detail);
      },
      error: (err) => {
        this.detailLoading.set(false);
        this.job.set(null);
        this.accessDeniedOrMissing.set(
          this.notifications.extractErrorMessage(
            err,
            'This job card is unavailable or you no longer have access.',
          ),
        );
      },
    });
  }

  private applyUpdatedJob(
    detail: JobDetailResponse,
    options?: { savedIssueId?: string; savedLabor?: boolean; savedQuote?: boolean },
  ): void {
    this.job.set(detail);
    if (options?.savedLabor || this.laborForm.controls.laborCharge.pristine) {
      this.laborForm.controls.laborCharge.setValue(detail.laborCharge);
      this.laborForm.controls.laborCharge.markAsPristine();
    }
    if (detail.diagnosis && (options?.savedQuote || this.quoteForm.controls.diagnosis.pristine)) {
      this.quoteForm.controls.diagnosis.setValue(detail.diagnosis);
      this.quoteForm.controls.diagnosis.markAsPristine();
    }
    if (detail.estimatedCost !== null && (options?.savedQuote || this.quoteForm.controls.estimatedCost.pristine)) {
      this.quoteForm.controls.estimatedCost.setValue(detail.estimatedCost);
      this.quoteForm.controls.estimatedCost.markAsPristine();
    }
    if (detail.estimateDecision && (options?.savedQuote || this.quoteForm.controls.decision.pristine)) {
      this.quoteForm.controls.decision.setValue(detail.estimateDecision);
      this.quoteForm.controls.decision.markAsPristine();
    }
    for (const issue of detail.issues) {
      const pair = this.issueFormMap.get(issue.issueId);
      if (pair) {
        const isSavedTarget = options?.savedIssueId === issue.issueId;
        if (isSavedTarget || pair.outcome.pristine) {
          pair.outcome.setValue(
            issue.outcome === 'FIXED' || issue.outcome === 'UNRESOLVED' ? issue.outcome : null,
          );
          pair.outcome.markAsPristine();
        }
        if (isSavedTarget || pair.resolution.pristine) {
          pair.resolution.setValue(issue.resolution ?? '');
          pair.resolution.markAsPristine();
        }
      } else {
        this.getIssueControls(issue);
      }
    }
    if (
      this.authService.isTechnician() &&
      detail.status === 'IN_REPAIR' &&
      !this.sparePartsLoaded &&
      !this.sparePartsLoading()
    ) {
      this.loadSpareParts();
    }
    if (
      (this.authService.isTechnician() &&
        (detail.status === 'WAITING_FOR_PARTS' ||
          (detail.status === 'ACCEPTED' && detail.firstDepartedAt !== null))) ||
      (this.authService.isAdmin() && detail.status === 'OPEN')
    ) {
      if (this.availableSlots().length === 0 && !this.slotsLoading()) {
        this.loadSlots(this.scheduleForm.controls.visitDate.value);
      }
    }
  }

  private loadSpareParts(): void {
    this.sparePartsLoading.set(true);
    this.sparePartsError.set(null);
    this.sparePartApi.list(true).subscribe({
      next: (parts) => {
        this.sparePartsLoading.set(false);
        this.sparePartsLoaded = true;
        this.spareParts.set(parts);
      },
      error: (err) => {
        this.sparePartsLoading.set(false);
        this.sparePartsLoaded = false;
        this.sparePartsError.set(
          this.notifications.extractErrorMessage(
            err,
            'Unable to load spare parts inventory right now.',
          ),
        );
      },
    });
  }

  private setupScheduleSlotStream(): void {
    this.scheduleSlotRequests$
      .pipe(
        tap((dateIso) => {
          this.activeScheduleDateIso = dateIso;
          this.slotsLoading.set(true);
          this.slotsForDateIso.set(null);
          this.availableSlots.set([]);
        }),
        switchMap((dateIso) =>
          this.publicBookingApi.getSlots(dateIso, true).pipe(
            map((slots) => ({ dateIso, slots })),
            catchError(() => of({ dateIso, slots: [] as SlotOptionDto[] })),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(({ dateIso, slots }) => {
        if (dateIso !== this.activeScheduleDateIso) {
          return;
        }
        const matchingDaySlots = slots.filter(
          (slot) =>
            shopDateIsoString(new Date(slot.visitStart), slot.timeZone || 'Asia/Kolkata') === dateIso,
        );
        this.slotsLoading.set(false);
        this.slotsForDateIso.set(dateIso);
        this.availableSlots.set(matchingDaySlots);
        if (
          matchingDaySlots.length > 0 &&
          !matchingDaySlots.some((s) => s.visitStart === this.scheduleForm.controls.visitStart.value)
        ) {
          this.scheduleForm.controls.visitStart.setValue(matchingDaySlots[0].visitStart);
        }
      });
  }

  private loadSlots(dateIso: string): void {
    this.scheduleSlotRequests$.next(dateIso);
  }

  private isSelectedSlotValidForScheduleDate(dateIso: string, visitStart: string): boolean {
    const chosenSlot = this.availableSlots().find((s) => s.visitStart === visitStart);
    if (!chosenSlot || this.slotsForDateIso() !== dateIso) {
      return false;
    }
    const slotShopDate = shopDateIsoString(
      new Date(chosenSlot.visitStart),
      chosenSlot.timeZone || 'Asia/Kolkata',
    );
    return slotShopDate === dateIso;
  }

  private generateUuid(): string {
    if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
      return crypto.randomUUID();
    }
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
      const r = (Math.random() * 16) | 0;
      const v = c === 'x' ? r : (r & 0x3) | 0x8;
      return v.toString(16);
    });
  }
}
