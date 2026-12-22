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
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DATE_LOCALE, provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import { PublicTrackResponse, SlotOptionDto } from '../../core/models';
import {
  CustomerBookingApiService,
  NotificationService,
  PublicBookingApiService,
} from '../../core/services';
import { ShopWindowPipe } from '../../shared/pipes/shop-format.pipes';
import {
  addDaysToIsoDate,
  isoDateToLocalDate,
  localDateToIso,
  shopDateIsoString,
} from '../../shared/utils/formatters';

export interface RescheduleBookingDialogData {
  readonly jobNumber: string;
  readonly deviceBrandModel: string;
  readonly visitStart: string;
  readonly visitEnd: string;
  readonly version?: number | null;
}

@Component({
  selector: 'app-reschedule-booking-dialog',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatButtonModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatRadioModule,
    ShopWindowPipe,
  ],
  providers: [provideNativeDateAdapter(), { provide: MAT_DATE_LOCALE, useValue: 'en-IN' }],
  templateUrl: './reschedule-booking-dialog.component.html',
  styleUrl: './reschedule-booking-dialog.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RescheduleBookingDialogComponent implements OnInit {
  readonly data = inject<RescheduleBookingDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef =
    inject<MatDialogRef<RescheduleBookingDialogComponent, PublicTrackResponse | null>>(MatDialogRef);
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly publicBookingApi = inject(PublicBookingApiService);
  private readonly customerApi = inject(CustomerBookingApiService);
  private readonly notifications = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly minDateIso = shopDateIsoString(new Date(), 'Asia/Kolkata');
  protected readonly minDate = isoDateToLocalDate(this.minDateIso) ?? new Date();

  protected readonly slots = signal<SlotOptionDto[]>([]);
  protected readonly slotsLoading = signal<boolean>(false);
  protected readonly slotsFailed = signal<boolean>(false);
  protected readonly submitting = signal<boolean>(false);
  protected readonly submitError = signal<string | null>(null);

  private readonly slotRequests$ = new Subject<{ dateIso: string; advanceIfEmpty: boolean }>();
  private activeSlotDateIso = this.minDateIso;

  readonly form = this.fb.group({
    visitDate: this.fb.control(this.minDateIso, [Validators.required]),
    visitStart: this.fb.control('', [Validators.required]),
  });

  private readonly visitDateValue = toSignal(this.form.controls.visitDate.valueChanges, {
    initialValue: this.minDateIso,
  });

  protected readonly selectedVisitDate = computed(() =>
    isoDateToLocalDate(this.visitDateValue()),
  );

  ngOnInit(): void {
    this.setupSlotStream();
    this.loadSlots(this.minDateIso, true);
  }

  onMaterialDateChange(date: Date | null): void {
    const iso = localDateToIso(date);
    if (!iso || iso < this.minDateIso) {
      return;
    }
    this.submitError.set(null);
    this.form.controls.visitDate.setValue(iso);
    this.form.controls.visitStart.setValue('');
    this.loadSlots(iso, false);
  }

  checkNextDay(): void {
    const currentIso = this.form.controls.visitDate.value || this.minDateIso;
    const nextIso = addDaysToIsoDate(currentIso, 1);
    this.submitError.set(null);
    this.form.controls.visitDate.setValue(nextIso);
    this.form.controls.visitStart.setValue('');
    this.loadSlots(nextIso, false);
  }

  retryLoadSlots(): void {
    this.loadSlots(this.form.controls.visitDate.value || this.minDateIso, false);
  }

  confirm(): void {
    if (this.submitting()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const visitStart = this.form.controls.visitStart.value;
    if (!visitStart) {
      this.form.controls.visitStart.markAsTouched();
      return;
    }
    this.submitting.set(true);
    this.submitError.set(null);
    this.customerApi
      .rescheduleMyBooking(this.data.jobNumber, {
        visitStart,
        version: this.data.version ?? null,
      })
      .subscribe({
        next: (updated) => {
          this.submitting.set(false);
          this.dialogRef.close(updated);
        },
        error: (err) => {
          this.submitting.set(false);
          this.submitError.set(
            this.notifications.extractErrorMessage(
              err,
              'Could not reschedule this visit. Please choose another available slot.',
            ),
          );
          this.loadSlots(this.form.controls.visitDate.value || this.minDateIso, false);
        },
      });
  }

  cancel(): void {
    if (this.submitting()) {
      return;
    }
    this.dialogRef.close(null);
  }

  private loadSlots(dateIso: string, advanceIfEmpty: boolean): void {
    this.slotRequests$.next({ dateIso, advanceIfEmpty });
  }

  private setupSlotStream(): void {
    this.slotRequests$
      .pipe(
        tap(({ dateIso }) => {
          this.activeSlotDateIso = dateIso;
          this.slotsFailed.set(false);
          this.slotsLoading.set(true);
          this.slots.set([]);
        }),
        switchMap(({ dateIso, advanceIfEmpty }) =>
          this.publicBookingApi.getSlots(dateIso, true).pipe(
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
          this.form.controls.visitDate.setValue(tomorrow);
          this.form.controls.visitStart.setValue('');
          this.loadSlots(tomorrow, false);
          return;
        }
        const matching = list.filter(
          (slot) =>
            shopDateIsoString(new Date(slot.visitStart), slot.timeZone || 'Asia/Kolkata') ===
            dateIso,
        );
        this.slotsLoading.set(false);
        this.slots.set(matching);
        const currentSelected = this.form.controls.visitStart.value;
        if (matching.length > 0 && !matching.some((s) => s.visitStart === currentSelected)) {
          this.form.controls.visitStart.setValue(matching[0].visitStart);
        } else if (matching.length === 0) {
          this.form.controls.visitStart.setValue('');
        }
      });
  }
}
