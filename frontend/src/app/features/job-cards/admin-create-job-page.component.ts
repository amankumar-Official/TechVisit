import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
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
import { RouterLink } from '@angular/router';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  AdminBookingCreatedResponse,
  CustomerDto,
  DEVICE_TYPE_OPTIONS,
  DeviceType,
  ISSUE_CATEGORY_OPTIONS,
  IssueCategory,
  SlotOptionDto,
} from '../../core/models';
import {
  AdminApiService,
  JobCardApiService,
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

export type AdminIssueGroup = FormGroup<{
  category: FormControl<IssueCategory>;
  symptom: FormControl<string>;
  privateDetails: FormControl<string>;
}>;

@Component({
  selector: 'app-admin-create-job-page',
  standalone: true,
  imports: [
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
  templateUrl: './admin-create-job-page.component.html',
  styleUrl: './admin-create-job-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminCreateJobPageComponent implements OnInit {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly adminApi = inject(AdminApiService);
  private readonly jobCardApi = inject(JobCardApiService);
  private readonly publicBookingApi = inject(PublicBookingApiService);
  private readonly notifications = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly deviceTypes = DEVICE_TYPE_OPTIONS;
  protected readonly issueCategories = ISSUE_CATEGORY_OPTIONS;
  readonly minDateIso = shopDateIsoString(new Date());
  protected readonly minDate = isoDateToLocalDate(this.minDateIso);

  protected readonly slots = signal<SlotOptionDto[]>([]);
  protected readonly slotsLoading = signal<boolean>(false);
  protected readonly slotsForDateIso = signal<string | null>(null);
  protected readonly lookupLoading = signal<boolean>(false);
  protected readonly lookupResult = signal<{ searched: boolean; customer: CustomerDto | null } | null>(null);
  protected readonly submitting = signal<boolean>(false);
  protected readonly createdBooking = signal<AdminBookingCreatedResponse | null>(null);

  private readonly slotRequests$ = new Subject<{ dateIso: string; advanceIfEmpty: boolean }>();
  private activeSlotDateIso = this.minDateIso;

  readonly form = this.fb.group({
    name: this.fb.control('', [Validators.required, Validators.maxLength(120)]),
    phone: this.fb.control('', [Validators.required, Validators.maxLength(20), indianPhoneValidator()]),
    email: this.fb.control('', [Validators.email, Validators.maxLength(180)]),
    deviceType: this.fb.control<DeviceType>('LAPTOP', [Validators.required]),
    deviceBrandModel: this.fb.control('', [
      Validators.required,
      Validators.maxLength(150),
      noContactLeakValidator(),
    ]),
    serialOrImei: this.fb.control('', [Validators.maxLength(80)]),
    reportedIssues: this.fb.array<AdminIssueGroup>([this.createIssueGroup('POWER_BATTERY')]),
    area: this.fb.control('', [Validators.required, Validators.maxLength(100), noContactLeakValidator()]),
    city: this.fb.control('Bengaluru', [Validators.required, Validators.maxLength(100), noContactLeakValidator()]),
    postalCode: this.fb.control('', [Validators.required, Validators.maxLength(20)]),
    addressLine: this.fb.control('', [Validators.required, Validators.maxLength(255)]),
    visitInstructions: this.fb.control('', [Validators.maxLength(500)]),
    visitDate: this.fb.control(this.minDateIso, [Validators.required]),
    visitStart: this.fb.control('', [Validators.required]),
    advancePaid: this.fb.control(0, [Validators.min(0)]),
    taxPercent: this.fb.control(18, [Validators.min(0), Validators.max(100)]),
  });

  get reportedIssues(): FormArray<AdminIssueGroup> {
    return this.form.controls.reportedIssues;
  }

  ngOnInit(): void {
    this.setupSlotStream();
    this.loadSlots(this.form.controls.visitDate.value, true);
  }

  createIssueGroup(category: IssueCategory = 'OTHER'): AdminIssueGroup {
    return this.fb.group({
      category: this.fb.control<IssueCategory>(category, [Validators.required]),
      symptom: this.fb.control('', [
        Validators.required,
        Validators.maxLength(500),
        noContactLeakValidator(),
      ]),
      privateDetails: this.fb.control('', [Validators.maxLength(1000)]),
    });
  }

  addIssue(): void {
    if (this.reportedIssues.length < 20) {
      this.reportedIssues.push(this.createIssueGroup('OTHER'));
    }
  }

  removeIssue(index: number): void {
    if (this.reportedIssues.length > 1) {
      this.reportedIssues.removeAt(index);
    }
  }

  lookupCustomer(): void {
    const phoneControl = this.form.controls.phone;
    phoneControl.markAsTouched();
    if (phoneControl.invalid || this.lookupLoading()) {
      return;
    }
    this.lookupLoading.set(true);
    this.adminApi.lookupCustomer({ phone: phoneControl.value.trim() }).subscribe({
      next: (res) => {
        this.lookupLoading.set(false);
        this.lookupResult.set({ searched: true, customer: res.customer });
        if (res.found && res.customer) {
          this.form.patchValue({
            name: res.customer.name,
            phone: res.customer.phone,
            email: res.customer.email ?? '',
          });
          this.notifications.info(`Found existing customer: ${res.customer.name}`);
        } else {
          this.notifications.info('No prior customer profile for this number; a new customer will be saved.');
        }
      },
      error: () => {
        this.lookupLoading.set(false);
      },
    });
  }

  onDateChange(dateIso: string): void {
    this.form.controls.visitStart.setValue('');
    this.slots.set([]);
    this.slotsForDateIso.set(null);
    if (dateIso) {
      this.loadSlots(dateIso, false);
    }
  }

  onMaterialDateChange(date: Date | null): void {
    const iso = localDateToIso(date);
    if (!iso) {
      return;
    }
    this.form.controls.visitDate.setValue(iso);
    this.onDateChange(iso);
  }

  selectedVisitDate(): Date | null {
    return isoDateToLocalDate(this.form.controls.visitDate.value);
  }

  submitPhoneBooking(): void {
    if (this.form.invalid || this.submitting() || this.slotsLoading()) {
      this.form.markAllAsTouched();
      return;
    }

    const raw = this.form.getRawValue();
    const chosenSlot = this.slots().find((s) => s.visitStart === raw.visitStart);
    const slotShopDate = chosenSlot
      ? shopDateIsoString(new Date(chosenSlot.visitStart), chosenSlot.timeZone || 'Asia/Kolkata')
      : '';
    if (!chosenSlot || slotShopDate !== raw.visitDate || this.slotsForDateIso() !== raw.visitDate) {
      this.form.controls.visitStart.setValue('');
      this.form.controls.visitStart.setErrors({ slotDateMismatch: true });
      this.form.markAllAsTouched();
      this.notifications.error('Selected visit window does not match the chosen date.');
      return;
    }
    this.submitting.set(true);
    this.jobCardApi
      .createByAdmin({
        name: raw.name.trim(),
        phone: raw.phone.trim(),
        email: raw.email.trim() || null,
        deviceType: raw.deviceType,
        deviceBrandModel: raw.deviceBrandModel.trim(),
        serialOrImei: raw.serialOrImei.trim() || null,
        reportedIssues: raw.reportedIssues.map((i) => ({
          category: i.category,
          symptom: i.symptom.trim(),
          privateDetails: i.privateDetails.trim() || null,
        })),
        area: raw.area.trim(),
        city: raw.city.trim(),
        postalCode: raw.postalCode.trim(),
        addressLine: raw.addressLine.trim(),
        visitInstructions: raw.visitInstructions.trim() || null,
        visitStart: raw.visitStart,
        advancePaid: Number(raw.advancePaid || 0),
        taxPercent: Number(raw.taxPercent ?? 18),
      })
      .subscribe({
        next: (created) => {
          this.submitting.set(false);
          this.createdBooking.set(created);
          this.notifications.success(`Created open phone booking ${created.jobNumber}.`);
        },
        error: () => {
          this.submitting.set(false);
        },
      });
  }

  async copyCode(code: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(code);
      this.notifications.success('Tracking code copied.');
    } catch {
      this.notifications.info('Copy the tracking code manually.');
    }
  }

  createAnother(): void {
    this.createdBooking.set(null);
    this.lookupResult.set(null);
    this.reportedIssues.clear();
    this.reportedIssues.push(this.createIssueGroup('POWER_BATTERY'));
    this.form.reset({
      name: '',
      phone: '',
      email: '',
      deviceType: 'LAPTOP',
      deviceBrandModel: '',
      serialOrImei: '',
      area: '',
      city: 'Bengaluru',
      postalCode: '',
      addressLine: '',
      visitInstructions: '',
      visitDate: this.minDateIso,
      visitStart: '',
      advancePaid: 0,
      taxPercent: 18,
    });
    this.loadSlots(this.minDateIso, true);
  }

  private setupSlotStream(): void {
    this.slotRequests$
      .pipe(
        tap(({ dateIso }) => {
          this.activeSlotDateIso = dateIso;
          this.slotsLoading.set(true);
          this.slotsForDateIso.set(null);
          this.slots.set([]);
        }),
        switchMap(({ dateIso, advanceIfEmpty }) =>
          this.publicBookingApi.getSlots(dateIso, true).pipe(
            map((list) => ({ dateIso, advanceIfEmpty, list })),
            catchError(() => of({ dateIso, advanceIfEmpty, list: [] as SlotOptionDto[] })),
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
          this.form.controls.visitDate.setValue(tomorrow);
          this.form.controls.visitStart.setValue('');
          this.loadSlots(tomorrow, false);
          return;
        }
        const matchingDaySlots = list.filter(
          (slot) =>
            shopDateIsoString(new Date(slot.visitStart), slot.timeZone || 'Asia/Kolkata') === dateIso,
        );
        this.slotsLoading.set(false);
        this.slotsForDateIso.set(dateIso);
        this.slots.set(matchingDaySlots);
        if (
          matchingDaySlots.length > 0 &&
          !matchingDaySlots.some((s) => s.visitStart === this.form.controls.visitStart.value)
        ) {
          this.form.controls.visitStart.setValue(matchingDaySlots[0].visitStart);
        }
      });
  }

  private loadSlots(dateIso: string, advanceIfEmpty: boolean): void {
    this.slotRequests$.next({ dateIso, advanceIfEmpty });
  }
}
