import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { SparePartResponse } from '../../core/models';
import { NotificationService, SparePartApiService } from '../../core/services';

export type SparePartDialogMode = 'add' | 'edit' | 'restock';

export interface SparePartDialogData {
  readonly mode: SparePartDialogMode;
  readonly part?: SparePartResponse;
}

export interface SparePartDialogResult {
  readonly savedPart: SparePartResponse;
}

@Component({
  selector: 'app-spare-part-dialog',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>
      @if (data.mode === 'add') {
        Add Spare Part
      } @else if (data.mode === 'restock') {
        Restock {{ currentPart()?.partName }}
      } @else {
        Edit {{ currentPart()?.partName }}
      }
    </h2>

    <mat-dialog-content class="tv-part-dialog-body">
      @if (conflictNotice(); as conflictMsg) {
        <div class="tv-conflict-alert" role="alert">
          {{ conflictMsg }}
        </div>
      }

      <form [formGroup]="form" class="tv-dialog-form" novalidate>
        @if (data.mode !== 'restock') {
          <mat-form-field appearance="outline">
            <mat-label>Part Name</mat-label>
            <input matInput formControlName="partName" maxlength="150" />
            @if (form.controls.partName.hasError('required')) {
              <mat-error>Part name is required.</mat-error>
            }
          </mat-form-field>

          <mat-form-field appearance="outline">
            <mat-label>Part Code (SKU)</mat-label>
            <input matInput formControlName="sku" maxlength="64" placeholder="e.g. BAT-01" />
            <mat-hint>Short unique code used to identify this spare part</mat-hint>
            @if (form.controls.sku.hasError('required')) {
              <mat-error>Part code (SKU) is required.</mat-error>
            }
          </mat-form-field>

          <div class="tv-two-col">
            <mat-form-field appearance="outline">
              <mat-label>Unit Price (INR)</mat-label>
              <input matInput type="number" step="0.01" min="0" formControlName="unitPrice" />
              @if (form.controls.unitPrice.hasError('required') || form.controls.unitPrice.hasError('min')) {
                <mat-error>Enter a valid unit price.</mat-error>
              }
            </mat-form-field>

            <mat-form-field appearance="outline">
              <mat-label>Low Stock Alert Level</mat-label>
              <input matInput type="number" min="0" formControlName="lowStockThreshold" />
              <mat-hint>Alert when stock reaches this count</mat-hint>
              @if (form.controls.lowStockThreshold.hasError('required') || form.controls.lowStockThreshold.hasError('min')) {
                <mat-error>Alert level must be 0 or higher.</mat-error>
              }
            </mat-form-field>
          </div>

          <mat-form-field appearance="outline">
            <mat-label>Stock Quantity</mat-label>
            <input matInput type="number" min="0" formControlName="stockQuantity" />
            @if (form.controls.stockQuantity.hasError('required') || form.controls.stockQuantity.hasError('min')) {
              <mat-error>Stock quantity must be 0 or higher.</mat-error>
            }
          </mat-form-field>
        } @else {
          <div class="tv-restock-summary">
            <p>
              Current Stock (v{{ currentPart()?.version }}):
              <strong>{{ currentPart()?.stockQuantity }}</strong> units
            </p>
          </div>

          <mat-form-field appearance="outline">
            <mat-label>Units to Add</mat-label>
            <input matInput type="number" min="1" formControlName="unitsToAdd" />
            @if (form.controls.unitsToAdd.hasError('min') || form.controls.unitsToAdd.hasError('required')) {
              <mat-error>Enter at least 1 unit to add.</mat-error>
            }
          </mat-form-field>

          <div class="tv-restock-preview">
            Resulting Stock Quantity: <strong>{{ previewNewStock() }}</strong> units
          </div>
        }
      </form>
    </mat-dialog-content>

    <mat-dialog-actions align="end">
      <button mat-button type="button" (click)="dialogRef.close()">Cancel</button>
      <button
        mat-flat-button
        color="primary"
        type="button"
        [disabled]="saving()"
        (click)="submit()"
      >
        {{ saving() ? 'Saving...' : data.mode === 'restock' ? 'Confirm Restock' : 'Save Part' }}
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .tv-part-dialog-body {
      min-width: min(440px, calc(100vw - 64px));
      width: 100%;
    }

    .tv-dialog-form {
      display: flex;
      flex-direction: column;
      gap: 10px;
      padding-top: 8px;
    }

    .tv-two-col {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 10px;
    }

    @media (max-width: 520px) {
      .tv-two-col {
        grid-template-columns: 1fr;
      }
    }

    .tv-conflict-alert {
      padding: 10px 12px;
      border-radius: 8px;
      margin-bottom: 10px;
      background: #fef2f2;
      border: 1px solid #fecaca;
      color: #991b1b;
      font-size: 0.88rem;
    }

    .tv-restock-summary p {
      margin: 0 0 6px;
      color: #334155;
    }

    .tv-restock-preview {
      padding: 10px 12px;
      border-radius: 8px;
      background: #eff6ff;
      border: 1px solid #bfdbfe;
      color: #1e3a8a;
    }
  `,
})
export class SparePartDialogComponent {
  readonly data = inject<SparePartDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<SparePartDialogComponent, SparePartDialogResult>>(MatDialogRef);
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly sparePartApi = inject(SparePartApiService);
  private readonly notifications = inject(NotificationService);

  protected readonly currentPart = signal<SparePartResponse | undefined>(this.data.part);
  protected readonly saving = signal<boolean>(false);
  protected readonly conflictNotice = signal<string | null>(null);

  readonly form = this.fb.group({
    partName: this.fb.control(this.data.part?.partName ?? '', [Validators.required, Validators.maxLength(150)]),
    sku: this.fb.control(this.data.part?.sku ?? '', [Validators.required, Validators.maxLength(64)]),
    unitPrice: this.fb.control(this.data.part?.unitPrice ?? 0, [Validators.required, Validators.min(0)]),
    stockQuantity: this.fb.control(this.data.part?.stockQuantity ?? 0, [Validators.required, Validators.min(0)]),
    lowStockThreshold: this.fb.control(this.data.part?.lowStockThreshold ?? 5, [
      Validators.required,
      Validators.min(0),
    ]),
    unitsToAdd: this.fb.control(5, [Validators.required, Validators.min(1)]),
  });

  private readonly formValues = toSignal(this.form.valueChanges, {
    initialValue: this.form.getRawValue(),
  });

  protected readonly previewNewStock = computed(() => {
    const base = this.currentPart()?.stockQuantity ?? 0;
    const toAdd = Number(this.formValues()?.unitsToAdd ?? 0);
    return base + (Number.isFinite(toAdd) && toAdd > 0 ? Math.floor(toAdd) : 0);
  });

  submit(): void {
    if (this.saving()) {
      return;
    }
    this.conflictNotice.set(null);

    if (this.data.mode === 'restock') {
      if (this.form.controls.unitsToAdd.invalid) {
        this.form.controls.unitsToAdd.markAsTouched();
        return;
      }
      const existing = this.currentPart();
      if (!existing) {
        return;
      }
      this.saving.set(true);
      this.sparePartApi
        .update(existing.id, {
          partName: existing.partName,
          sku: existing.sku,
          unitPrice: existing.unitPrice,
          stockQuantity: this.previewNewStock(),
          lowStockThreshold: existing.lowStockThreshold,
          version: existing.version,
        })
        .subscribe({
          next: (savedPart) => {
            this.saving.set(false);
            this.dialogRef.close({ savedPart });
          },
          error: (err) => this.handleSaveError(err),
        });
      return;
    }

    if (
      this.form.controls.partName.invalid ||
      this.form.controls.sku.invalid ||
      this.form.controls.unitPrice.invalid ||
      this.form.controls.stockQuantity.invalid ||
      this.form.controls.lowStockThreshold.invalid
    ) {
      this.form.markAllAsTouched();
      return;
    }

    const raw = this.form.getRawValue();
    this.saving.set(true);

    if (this.data.mode === 'add') {
      this.sparePartApi
        .create({
          partName: raw.partName.trim(),
          sku: raw.sku.trim(),
          unitPrice: Number(raw.unitPrice),
          stockQuantity: Math.floor(Number(raw.stockQuantity)),
          lowStockThreshold: Math.floor(Number(raw.lowStockThreshold)),
        })
        .subscribe({
          next: (savedPart) => {
            this.saving.set(false);
            this.dialogRef.close({ savedPart });
          },
          error: (err) => this.handleSaveError(err),
        });
      return;
    }

    const existing = this.currentPart();
    if (!existing) {
      this.saving.set(false);
      return;
    }
    this.sparePartApi
      .update(existing.id, {
        partName: raw.partName.trim(),
        sku: raw.sku.trim(),
        unitPrice: Number(raw.unitPrice),
        stockQuantity: Math.floor(Number(raw.stockQuantity)),
        lowStockThreshold: Math.floor(Number(raw.lowStockThreshold)),
        version: existing.version,
      })
      .subscribe({
        next: (savedPart) => {
          this.saving.set(false);
          this.dialogRef.close({ savedPart });
        },
        error: (err) => this.handleSaveError(err),
      });
  }

  private handleSaveError(err: unknown): void {
    this.saving.set(false);
    const status = (err as { status?: number })?.status;
    if (status === 409 && this.currentPart()) {
      const targetId = this.currentPart()!.id;
      this.sparePartApi.list(true).subscribe({
        next: (parts) => {
          const live = parts.find((p) => p.id === targetId);
          if (live) {
            this.currentPart.set(live);
            this.form.patchValue({
              partName: live.partName,
              sku: live.sku,
              unitPrice: live.unitPrice,
              stockQuantity: live.stockQuantity,
              lowStockThreshold: live.lowStockThreshold,
            });
            this.conflictNotice.set(
              `Stock changed concurrently (live stock is now ${live.stockQuantity}, version ${live.version}). Review the updated values before resubmitting.`,
            );
          } else {
            this.conflictNotice.set(this.notifications.extractErrorMessage(err));
          }
        },
      });
      return;
    }
    this.conflictNotice.set(this.notifications.extractErrorMessage(err));
  }
}
