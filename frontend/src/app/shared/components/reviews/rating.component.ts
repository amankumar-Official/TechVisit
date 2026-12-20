import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { TechnicianRating } from '../../../core/models';

@Component({
  selector: 'app-rating',
  standalone: true,
  imports: [DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` @if (score(); as item) {
    @if (item.count > 0) {
      <span
        ><b aria-hidden="true">★</b> {{ item.average | number: '1.1-1' }} / 5 · {{ item.count }}
        {{ item.count === 1 ? 'review' : 'reviews' }}</span
      >
    } @else {
      <span>No ratings yet</span>
    }
  }`,
  styles: `
    :host {
      display: block;
    }
    span {
      display: inline-block;
      margin-top: 4px;
      color: #465474;
      font-size: 0.88rem;
    }
    b {
      color: #ae6300;
      font-size: 1.1rem;
    }
  `,
})
export class RatingComponent {
  readonly score = input<TechnicianRating | undefined>();
}
