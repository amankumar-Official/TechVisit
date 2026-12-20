import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { PublicTrackResponse } from '../../../core/models';
import { NotificationService } from '../../../core/services';
import { ReviewApiService } from '../../../core/services/review-api.service';

@Component({
  selector: 'app-review-editor',
  standalone: true,
  imports: [FormsModule, MatButtonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './review-editor.component.html',
  styleUrl: './review-editor.component.scss',
})
export class ReviewEditorComponent {
  readonly job = input.required<PublicTrackResponse>();
  readonly saved = output<void>();
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly stars = [1, 2, 3, 4, 5];
  protected readonly labels = ['', 'Poor', 'Fair', 'Good', 'Very good', 'Excellent'];
  protected rating = 0;
  protected comment = '';
  private version: number | null = null;
  private number = '';
  private readonly api = inject(ReviewApiService);
  private readonly toast = inject(NotificationService);
  private readonly destroy = inject(DestroyRef);

  protected open(dialog: HTMLDialogElement) {
    const job = this.job();
    this.number = job.jobNumber;
    this.version = job.review?.version ?? null;
    this.rating = job.review?.rating ?? 0;
    this.comment = job.review?.comment ?? '';
    this.error.set('');
    dialog.showModal();
  }
  protected submit(dialog: HTMLDialogElement) {
    if (this.busy() || !this.rating || this.number !== this.job().jobNumber) return;
    this.busy.set(true);
    this.error.set('');
    const trimmedComment = this.comment.trim();
    this.api
      .save(this.number, {
        rating: this.rating,
        comment: trimmedComment,
        shareComment: !!trimmedComment,
        version: this.version,
      })
      .pipe(takeUntilDestroyed(this.destroy))
      .subscribe({
        next: () => {
          this.busy.set(false);
          dialog.close();
          this.saved.emit();
          this.toast.success('Thank you. Your rating has been saved.');
        },
        error: (err) => {
          this.busy.set(false);
          this.error.set(
            this.toast.extractErrorMessage(err, 'We could not save your review. Please try again.'),
          );
        },
      });
  }
}
