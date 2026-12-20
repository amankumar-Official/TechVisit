import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';

export interface ConfirmDialogData {
  readonly title: string;
  readonly message: string;
  readonly confirmLabel?: string;
  readonly cancelLabel?: string;
  readonly requireReason?: boolean;
  readonly reasonLabel?: string;
  readonly reasonPlaceholder?: string;
  readonly destructive?: boolean;
}

export interface ConfirmDialogResult {
  readonly confirmed: boolean;
  readonly reason?: string;
}

@Component({
  selector: 'app-confirm-dialog',
  standalone: true,
  imports: [
    MatDialogModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 mat-dialog-title>{{ data.title }}</h2>
    <mat-dialog-content class="tv-dialog-content">
      <p class="tv-dialog-message">{{ data.message }}</p>
      @if (data.requireReason) {
        <mat-form-field appearance="outline" class="tv-dialog-field">
          <mat-label>{{ data.reasonLabel || 'Reason' }}</mat-label>
          <textarea
            matInput
            rows="3"
            [formControl]="reasonControl"
            [placeholder]="data.reasonPlaceholder || 'Enter a clear reason'"
            maxlength="500"
          ></textarea>
          @if (reasonControl.hasError('required') && reasonControl.touched) {
            <mat-error>Please enter a reason before continuing.</mat-error>
          }
        </mat-form-field>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" (click)="cancel()">
        {{ data.cancelLabel || 'Cancel' }}
      </button>
      <button
        mat-flat-button
        [color]="data.destructive ? 'warn' : 'primary'"
        type="button"
        (click)="confirm()"
      >
        {{ data.confirmLabel || 'Confirm' }}
      </button>
    </mat-dialog-actions>
  `,
  styles: `
    .tv-dialog-content {
      min-width: min(420px, calc(100vw - 64px));
      width: 100%;
    }

    .tv-dialog-message {
      margin: 0 0 12px;
      color: #334155;
      line-height: 1.5;
    }

    .tv-dialog-field {
      width: 100%;
    }
  `,
})
export class ConfirmDialogComponent {
  readonly data = inject<ConfirmDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<ConfirmDialogComponent, ConfirmDialogResult>>(MatDialogRef);
  private decisionSubmitted = false;

  readonly reasonControl = new FormControl('', {
    nonNullable: true,
    validators: this.data.requireReason ? [Validators.required, Validators.maxLength(500)] : [Validators.maxLength(500)],
  });

  cancel(): void {
    if (this.decisionSubmitted) {
      return;
    }
    this.decisionSubmitted = true;
    this.dialogRef.close({ confirmed: false });
  }

  confirm(): void {
    if (this.decisionSubmitted) {
      return;
    }
    if (this.data.requireReason) {
      this.reasonControl.markAsTouched();
      if (this.reasonControl.invalid || this.reasonControl.value.trim().length === 0) {
        return;
      }
      this.decisionSubmitted = true;
      this.dialogRef.close({ confirmed: true, reason: this.reasonControl.value.trim() });
      return;
    }
    this.decisionSubmitted = true;
    this.dialogRef.close({ confirmed: true });
  }
}
