import { PhotoPickerComponent } from '../../shared/components/photos/photo-picker.component';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import {
  FormArray,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MAT_DATE_LOCALE, provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { readSelection } from '../../core/models/repair-selection';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  BookingCreatedResponse,
  CreatePublicBookingRequest,
  CustomerProfileDto,
  DEVICE_TYPE_OPTIONS,
  DeviceType,
  ISSUE_CATEGORY_OPTIONS,
  IssueCategory,
  SlotOptionDto,
} from '../../core/models';
import {
  AuthService,
  CustomerBookingApiService,
  NotificationService,
  PublicBookingApiService,
} from '../../core/services';
import { StatusBadgeComponent } from '../../shared/components';
import { ShopWindowPipe } from '../../shared/pipes/shop-format.pipes';
import {
  addDaysToIsoDate,
  indianPhoneValidator,
  isoDateToLocalDate,
  localDateToIso,
  noContactLeakValidator,
  shopDateIsoString,
} from '../../shared/utils/formatters';

export type IssueFormGroup = FormGroup<{
  category: FormControl<IssueCategory>;
  symptom: FormControl<string>;
  privateDetails: FormControl<string>;
  photos: FormControl<File[]>;
}>;

@Component({
  selector: 'app-booking-page',
  standalone: true,
  imports: [
    PhotoPickerComponent,
    ReactiveFormsModule,
    RouterLink,
    MatCardModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatButtonModule,
    MatIconModule,
    MatRadioModule,
    StatusBadgeComponent,
    ShopWindowPipe,
  ],
  providers: [provideNativeDateAdapter(), { provide: MAT_DATE_LOCALE, useValue: 'en-IN' }],
  templateUrl: './booking-page.component.html',
  styleUrls: [
    './booking-page.component.scss',
    './booking-confirmation.scss',
    './booking-steps.scss',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BookingPageComponent implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly bookingApi = inject(PublicBookingApiService);
  private readonly customerApi = inject(CustomerBookingApiService);
  protected readonly authService = inject(AuthService);
  private readonly notifications = inject(NotificationService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  protected readonly step = signal(0);
  protected readonly steps = ['Device', 'Visit time', 'Address'];
  private readonly destroyRef = inject(DestroyRef);

  protected readonly loadedProfile = signal<CustomerProfileDto | null>(null);

  protected readonly deviceTypes = DEVICE_TYPE_OPTIONS;
  protected readonly issueCategories = ISSUE_CATEGORY_OPTIONS;
  readonly minDateIso = shopDateIsoString(new Date());
  protected readonly minDate = isoDateToLocalDate(this.minDateIso);

  protected readonly slots = signal<SlotOptionDto[]>([]);
  protected readonly slotsFailed = signal(false);
  protected readonly slotsLoading = signal<boolean>(false);
  protected readonly slotsForDateIso = signal<string | null>(null);
  protected readonly uploadProgress = signal<number | null>(null);
  protected readonly submitting = signal<boolean>(false);
  protected readonly confirmation = signal<BookingCreatedResponse | null>(null);
  protected readonly serverErrorMessage = signal<string | null>(null);

  private readonly slotRequests$ = new Subject<{ dateIso: string; advanceIfEmpty: boolean }>();
  private activeSlotDateIso = this.minDateIso;

  readonly bookingForm = this.fb.group({
    name: this.fb.control('', [Validators.required, Validators.maxLength(120)]),
    phone: this.fb.control('', [
      Validators.required,
      Validators.maxLength(20),
      indianPhoneValidator(),
    ]),
    email: this.fb.control('', [Validators.email, Validators.maxLength(180)]),
    deviceType: this.fb.control<DeviceType>('LAPTOP', [Validators.required]),
    deviceBrandModel: this.fb.control('', [
      Validators.required,
      Validators.maxLength(150),
      noContactLeakValidator(),
    ]),
    reportedIssues: this.fb.array<IssueFormGroup>([this.createIssueGroup('POWER_BATTERY')]),
    area: this.fb.control('', [
      Validators.required,
      Validators.maxLength(100),
      noContactLeakValidator(),
    ]),
    city: this.fb.control('Bengaluru', [
      Validators.required,
      Validators.maxLength(100),
      noContactLeakValidator(),
    ]),
    postalCode: this.fb.control('', [Validators.required, Validators.maxLength(20)]),
    addressLine: this.fb.control('', [Validators.required, Validators.maxLength(255)]),
    visitInstructions: this.fb.control('', [Validators.maxLength(500)]),
    visitDate: this.fb.control(this.minDateIso, [Validators.required]),
    visitStart: this.fb.control('', [Validators.required]),
  });

  protected readonly formSnapshot = toSignal(this.bookingForm.valueChanges, {
    initialValue: this.bookingForm.getRawValue(),
  });

  protected readonly selectedVisitDate = computed(() =>
    isoDateToLocalDate(this.formSnapshot().visitDate),
  );

  protected readonly selectedSlot = computed(() => {
    const start = this.formSnapshot()?.visitStart;
    return this.slots().find((s) => s.visitStart === start) ?? null;
  });

  get reportedIssues(): FormArray<IssueFormGroup> {
    return this.bookingForm.controls.reportedIssues;
  }

  ngOnInit(): void {
    const selected = readSelection(this.route.snapshot.queryParamMap);
    if (selected) {
      this.bookingForm.controls.deviceType.setValue(selected.device.type);
      this.reportedIssues.clear();
      if (!selected.issues.length) this.reportedIssues.push(this.createIssueGroup('OTHER'));
      selected.issues.forEach((category) =>
        this.reportedIssues.push(this.createIssueGroup(category)),
      );
    }
    this.setupSlotStream();
    this.loadSlotsForDate(this.bookingForm.controls.visitDate.value, true);
    if (this.authService.isCustomer()) {
      this.customerApi.getProfile(true).subscribe({
        next: (profile) => {
          this.loadedProfile.set(profile);
          this.applyProfileDefaults(profile);
        },
        error: () => {
          // Non-fatal fallback; customer can review fields manually
        },
      });
    }
  }

  private applyProfileDefaults(profile: CustomerProfileDto): void {
    const controls = this.bookingForm.controls;
    if (!controls.name.value) {
      controls.name.setValue(profile.fullName);
    }
    if (!controls.phone.value) {
      controls.phone.setValue(profile.phone);
    }
    if (!controls.email.value && profile.email) {
      controls.email.setValue(profile.email);
    }
  }

  createIssueGroup(defaultCategory: IssueCategory = 'OTHER'): IssueFormGroup {
    return this.fb.group({
      category: this.fb.control<IssueCategory>(defaultCategory, [Validators.required]),
      symptom: this.fb.control('', [
        Validators.required,
        Validators.maxLength(500),
        noContactLeakValidator(),
      ]),
      privateDetails: this.fb.control('', [Validators.maxLength(1000)]),
      photos: this.fb.control<File[]>([]),
    });
  }

  addIssue(): void {
    if (this.reportedIssues.length >= 20) {
      this.notifications.info('A maximum of 20 problems can be submitted on one request.');
      return;
    }
    this.reportedIssues.push(this.createIssueGroup('OTHER'));
  }

  removeIssue(index: number): void {
    if (this.reportedIssues.length <= 1) {
      return;
    }
    this.reportedIssues.removeAt(index);
  }

  onDateChange(dateIso: string): void {
    this.bookingForm.controls.visitStart.setValue('');
    this.slots.set([]);
    this.slotsForDateIso.set(null);
    if (dateIso) {
      this.loadSlotsForDate(dateIso, false);
    }
  }

  onMaterialDateChange(date: Date | null): void {
    const iso = localDateToIso(date);
    if (!iso) {
      return;
    }
    this.bookingForm.controls.visitDate.setValue(iso);
    this.onDateChange(iso);
  }

  selectTomorrow(): void {
    const tomorrow = addDaysToIsoDate(this.bookingForm.controls.visitDate.value, 1);
    this.bookingForm.controls.visitDate.setValue(tomorrow);
    this.onDateChange(tomorrow);
  }

  protected goBackTo(target: number): void {
    if (target < 0 || target >= this.step() || this.submitting()) return;
    this.changeStep(target);
  }

  private changeStep(target: number): void {
    this.step.set(target);
    this.serverErrorMessage.set(null);
    this.focusFirst('#visit-title');
  }

  private focusFirst(selector: string): void {
    requestAnimationFrame(() => {
      const element = document.querySelector<HTMLElement>(selector);
      element?.focus({ preventScroll: true });
      element?.scrollIntoView?.({ block: 'center' });
    });
  }

  protected onPrimaryAction(event: Event): void {
    if (this.step() < 2) {
      event.preventDefault();
      this.advance();
    }
  }

  protected handleEnterKey(event: Event): void {
    const target = event.target as HTMLElement | null;
    if (this.step() < 2 && target?.tagName !== 'TEXTAREA' && target?.tagName !== 'BUTTON') {
      event.preventDefault();
      this.advance();
    }
  }

  protected advance(): void {
    if (this.submitting()) return;
    const fields = this.bookingForm.controls;
    const device = [fields.deviceType, fields.deviceBrandModel, fields.reportedIssues];
    const time = [fields.visitDate, fields.visitStart];
    if (this.step() >= 1 && this.slotsLoading()) return;
    const incomplete = device.some((field) => field.invalid)
      ? 0
      : this.step() >= 1 && time.some((field) => field.invalid)
        ? 1
        : -1;
    if (incomplete >= 0) {
      this.step.set(incomplete);
      (incomplete === 0 ? device : time).forEach((field) => field.markAllAsTouched());
      this.focusFirst(
        '.tv-booking-form mat-card:not([hidden]) input.ng-invalid, .tv-booking-form mat-card:not([hidden]) textarea.ng-invalid, .tv-booking-form mat-card:not([hidden]) .tv-date-field input',
      );
      return;
    }
    if (this.step() < 2) {
      this.changeStep(this.step() + 1);
      return;
    }
    this.submitBooking();
    if (this.bookingForm.invalid)
      this.focusFirst('.tv-booking-form mat-card:not([hidden]) input.ng-invalid');
  }

  submitBooking(): void {
    this.serverErrorMessage.set(null);
    if (this.bookingForm.invalid || this.submitting() || this.slotsLoading()) {
      this.bookingForm.markAllAsTouched();
      return;
    }

    const raw = this.bookingForm.getRawValue();
    const chosenSlot = this.slots().find((s) => s.visitStart === raw.visitStart);
    const slotShopDate = chosenSlot
      ? shopDateIsoString(new Date(chosenSlot.visitStart), chosenSlot.timeZone || 'Asia/Kolkata')
      : '';
    if (!chosenSlot || slotShopDate !== raw.visitDate || this.slotsForDateIso() !== raw.visitDate) {
      this.bookingForm.controls.visitStart.setValue('');
      this.bookingForm.controls.visitStart.setErrors({ slotDateMismatch: true });
      this.bookingForm.markAllAsTouched();
      this.changeStep(1);
      this.serverErrorMessage.set(
        'Selected visit window does not match the chosen date. Choose an available window for this day.',
      );
      return;
    }
    const payload: CreatePublicBookingRequest = {
      name: raw.name.trim(),
      phone: raw.phone.trim(),
      email: raw.email.trim() || null,
      deviceType: raw.deviceType,
      deviceBrandModel: raw.deviceBrandModel.trim(),
      reportedIssues: raw.reportedIssues.map((item) => ({
        category: item.category,
        symptom: item.symptom.trim(),
        privateDetails: item.privateDetails.trim() || null,
      })),
      area: raw.area.trim(),
      city: raw.city.trim(),
      postalCode: raw.postalCode.trim(),
      addressLine: raw.addressLine.trim(),
      visitInstructions: raw.visitInstructions.trim() || null,
      visitStart: raw.visitStart,
    };

    this.submitting.set(true);
    const photos = raw.reportedIssues.map((issue) => issue.photos);
    this.uploadProgress.set(photos.some((files) => files.length) ? 0 : null);
    this.bookingApi
      .createRequest(payload, photos, (value) => this.uploadProgress.set(value))
      .subscribe({
        next: (created) => {
          this.submitting.set(false);
          this.uploadProgress.set(null);
          this.confirmation.set(created);
          this.focusFirst('#request-received');
          this.notifications.success(
            `Booking ${created.jobNumber} created. Save your tracking code.`,
          );
        },
        error: (err) => {
          this.submitting.set(false);
          this.uploadProgress.set(null);
          this.serverErrorMessage.set(this.notifications.extractErrorMessage(err));
          this.focusFirst('.tv-booking-form [role="alert"]');
        },
      });
  }

  async copyTrackingCode(code: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(code);
      this.notifications.success('Tracking code copied to clipboard.');
    } catch {
      this.notifications.info('Select and copy the tracking code manually.');
    }
  }

  printConfirmation(): void {
    window.print();
  }

  goToTrackWithCredentials(created: BookingCreatedResponse): void {
    this.bookingApi.setPendingTrackingHandoff(created.jobNumber, created.trackingCode);
    void this.router.navigate(['/track']);
  }

  startAnotherBooking(): void {
    const profile = this.loadedProfile();
    this.confirmation.set(null);
    this.changeStep(0);
    this.serverErrorMessage.set(null);
    this.reportedIssues.clear();
    this.reportedIssues.push(this.createIssueGroup('POWER_BATTERY'));
    this.bookingForm.reset({
      name: profile?.fullName ?? '',
      phone: profile?.phone ?? '',
      email: profile?.email ?? '',
      deviceType: 'LAPTOP',
      deviceBrandModel: '',
      area: '',
      city: 'Bengaluru',
      postalCode: '',
      addressLine: '',
      visitInstructions: '',
      visitDate: this.minDateIso,
      visitStart: '',
    });
    this.loadSlotsForDate(this.minDateIso, true);
  }

  private setupSlotStream(): void {
    this.slotRequests$
      .pipe(
        tap(({ dateIso }) => {
          this.activeSlotDateIso = dateIso;
          this.slotsFailed.set(false);
          this.slotsLoading.set(true);
          this.slotsForDateIso.set(null);
          this.slots.set([]);
        }),
        switchMap(({ dateIso, advanceIfEmpty }) =>
          this.bookingApi.getSlots(dateIso, true).pipe(
            map((list) => ({ dateIso, advanceIfEmpty, list })),
            catchError(() => {
              this.slotsFailed.set(true);
              return of({ dateIso, advanceIfEmpty: false, list: [] as SlotOptionDto[] });
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(({ dateIso, advanceIfEmpty, list }) => {
        if (dateIso !== this.activeSlotDateIso) {
          return;
        }
        if (advanceIfEmpty && list.length === 0 && dateIso === this.minDateIso) {
          const tomorrow = addDaysToIsoDate(dateIso, 1);
          this.bookingForm.controls.visitDate.setValue(tomorrow);
          this.bookingForm.controls.visitStart.setValue('');
          this.loadSlotsForDate(tomorrow, false);
          return;
        }
        const matchingDaySlots = list.filter(
          (slot) =>
            shopDateIsoString(new Date(slot.visitStart), slot.timeZone || 'Asia/Kolkata') ===
            dateIso,
        );
        this.slotsLoading.set(false);
        this.slotsForDateIso.set(dateIso);
        this.slots.set(matchingDaySlots);
        if (
          matchingDaySlots.length > 0 &&
          !matchingDaySlots.some((s) => s.visitStart === this.bookingForm.controls.visitStart.value)
        ) {
          this.bookingForm.controls.visitStart.setValue(matchingDaySlots[0].visitStart);
        }
      });
  }

  private loadSlotsForDate(dateIso: string, advanceIfTodayEmpty: boolean): void {
    this.slotRequests$.next({ dateIso, advanceIfEmpty: advanceIfTodayEmpty });
  }
}
