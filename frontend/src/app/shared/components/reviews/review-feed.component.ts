import { ChangeDetectionStrategy, Component, DestroyRef, inject, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatIconModule } from '@angular/material/icon';
import { catchError, of } from 'rxjs';
import { PublicReview } from '../../../core/models';
import { AuthService, NotificationService } from '../../../core/services';
import { ReviewApiService } from '../../../core/services/review-api.service';
import { DeviceLabelPipe } from '../../pipes/shop-format.pipes';
import { ratingLabel } from '../../utils/formatters';

@Component({
  selector: 'app-review-feed',
  standalone: true,
  imports: [DeviceLabelPipe, MatIconModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` @if (reviews().length) {
    <section aria-labelledby="review-heading">
      <h2 id="review-heading">What customers say</h2>
      <p>
        Feedback from customers with completed repairs.
        @if (!isAuthenticated()) {
          Sign in to like or dislike reviews.
        }
      </p>
      <div class="quotes">
        @for (item of reviews(); track item.id) {
          <article>
            <div
              class="rating-head"
              [attr.aria-label]="item.rating + ' out of 5 stars, ' + ratingLabel(item.rating)"
            >
              <span class="stars" aria-hidden="true">
                @for (n of starRange; track n) {
                  <span [class.filled]="n <= item.rating">★</span>
                }
              </span>
              <strong class="rating-score"
                >{{ item.rating }}.0 · {{ ratingLabel(item.rating) }}</strong
              >
            </div>

            <blockquote>{{ item.comment }}</blockquote>

            <footer>
              <strong class="customer-name" data-testid="review-customer-name">{{
                item.customerName || 'Verified Customer'
              }}</strong>

              @if (isAuthenticated()) {
                <div class="vote-row" role="group" aria-label="Was this review helpful?">
                  <button
                    type="button"
                    class="vote-pill"
                    data-testid="review-helpful-btn"
                    [class.voted]="item.myVote === 'HELPFUL'"
                    [attr.aria-pressed]="item.myVote === 'HELPFUL'"
                    [disabled]="isVoting(item.id)"
                    (click)="onVote(item, true)"
                  >
                    <mat-icon aria-hidden="true">thumb_up</mat-icon>
                    <span>Helpful for {{ item.helpfulCount }}</span>
                  </button>
                  <button
                    type="button"
                    class="vote-pill vote-pill--compact"
                    data-testid="review-not-helpful-btn"
                    aria-label="Mark review as not helpful"
                    [class.voted-down]="item.myVote === 'NOT_HELPFUL'"
                    [attr.aria-pressed]="item.myVote === 'NOT_HELPFUL'"
                    [disabled]="isVoting(item.id)"
                    (click)="onVote(item, false)"
                  >
                    <mat-icon aria-hidden="true">thumb_down</mat-icon>
                    <span>{{ item.notHelpfulCount }}</span>
                  </button>
                </div>
              }

              <span class="meta">
                <span class="verified">✓ Verified visit</span> ·
                {{ item.deviceType | deviceLabel }}
                @if (!isAuthenticated() && item.helpfulCount > 0) {
                  <span> · {{ item.helpfulCount }} found helpful</span>
                }
              </span>
            </footer>
          </article>
        }
      </div>
    </section>
  }`,
  styles: `
    section {
      max-width: 1264px;
      margin: auto;
      padding: 48px clamp(22px, 4vw, 42px) 14px;
    }
    h2 {
      font-size: clamp(1.85rem, 3.1vw, 2.6rem);
      line-height: 1.1;
      letter-spacing: -0.05em;
      margin: 0;
    }
    p {
      margin: 10px 0 24px;
      color: var(--muted);
    }
    .quotes {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 300px), 1fr));
      gap: 18px;
    }
    article {
      padding: 22px;
      border: 1px solid #dae3f3;
      background: linear-gradient(160deg, #f6f9ff, white);
      border-radius: 18px;
      display: flex;
      flex-direction: column;
      gap: 14px;
      min-width: 0;
    }
    .rating-head {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
    }
    .stars {
      display: inline-flex;
      gap: 2px;
      font-size: 1.15rem;
      color: #cbd5e1;
      line-height: 1;
    }
    .stars .filled {
      color: #0c7c3f;
    }
    .rating-score {
      color: var(--ink);
      font-size: 0.95rem;
      font-weight: 700;
    }
    blockquote {
      margin: 0;
      line-height: 1.55;
      color: var(--ink);
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      max-height: 12em;
      overflow: auto;
    }
    footer {
      margin-top: auto;
      display: flex;
      flex-direction: column;
      gap: 10px;
      color: var(--muted);
      font-size: 0.88rem;
    }
    .customer-name {
      color: #334155;
      font-size: 0.92rem;
      font-weight: 600;
      overflow-wrap: anywhere;
    }
    .vote-row {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
    }
    .vote-pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      min-height: 34px;
      padding: 4px 12px;
      border-radius: 999px;
      border: 1px solid #cbd5e1;
      background: #ffffff;
      color: #475569;
      font: inherit;
      font-size: 0.83rem;
      font-weight: 600;
      cursor: pointer;
      transition:
        border-color 0.15s ease,
        background-color 0.15s ease,
        color 0.15s ease;
    }
    .vote-pill mat-icon {
      font-size: 16px;
      width: 16px;
      height: 16px;
    }
    .vote-pill:hover:not(:disabled) {
      border-color: #94a3b8;
      background: #f8fafc;
    }
    .vote-pill:disabled {
      opacity: 0.65;
      cursor: progress;
    }
    .vote-pill.voted {
      border-color: #16a34a;
      background: #dcfce7;
      color: #166534;
    }
    .vote-pill.voted-down {
      border-color: #dc2626;
      background: #fef2f2;
      color: #991b1b;
    }
    .verified {
      color: #087559;
      font-weight: 700;
    }
    @media (max-width: 365px) {
      section {
        padding-inline: 16px;
      }
    }
  `,
})
export class ReviewFeedComponent implements OnInit {
  private readonly api = inject(ReviewApiService);
  private readonly auth = inject(AuthService);
  private readonly notify = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly starRange = [1, 2, 3, 4, 5] as const;
  protected readonly isAuthenticated = this.auth.isAuthenticated;
  protected readonly reviews = signal<PublicReview[]>([]);
  private readonly votingIds = signal<ReadonlySet<number>>(new Set());

  ngOnInit(): void {
    this.api
      .latest()
      .pipe(
        catchError(() => of<PublicReview[]>([])),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((items) => this.reviews.set(items));
  }

  protected ratingLabel(rating: number): string {
    return ratingLabel(rating);
  }

  protected isVoting(reviewId: number): boolean {
    return this.votingIds().has(reviewId);
  }

  protected onVote(item: PublicReview, helpful: boolean): void {
    if (!this.isAuthenticated() || this.isVoting(item.id)) {
      return;
    }
    this.setVoting(item.id, true);
    this.api
      .vote(item.id, helpful)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.reviews.update((list) =>
            list.map((entry) => (entry.id === updated.id ? updated : entry)),
          );
          this.setVoting(item.id, false);
        },
        error: () => {
          this.setVoting(item.id, false);
          this.notify.error('Could not save your feedback vote. Please try again.');
        },
      });
  }

  private setVoting(reviewId: number, active: boolean): void {
    this.votingIds.update((current) => {
      const next = new Set(current);
      if (active) {
        next.add(reviewId);
      } else {
        next.delete(reviewId);
      }
      return next;
    });
  }
}
