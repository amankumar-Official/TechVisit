import {
  ChangeDetectionStrategy,
  Component,
  effect,
  input,
  signal,
  untracked,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { JobTimelineEventDto, PublicTimelineEventDto } from '../../../core/models';
import { ShopDateTimePipe } from '../../pipes/shop-format.pipes';
import { StatusBadgeComponent } from '../status-badge/status-badge.component';

export type TimelineEntry = PublicTimelineEventDto | JobTimelineEventDto;

@Component({
  selector: 'app-timeline-card',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, StatusBadgeComponent, ShopDateTimePipe],
  template: `
    <mat-card appearance="outlined" data-testid="timeline-card">
      <mat-card-header class="tv-timeline-header">
        <div>
          <mat-card-title>{{ title() }}</mat-card-title>
        </div>
        <button
          mat-icon-button
          type="button"
          data-testid="toggle-timeline-btn"
          [attr.aria-expanded]="expanded()"
          [attr.aria-label]="(expanded() ? 'Hide ' : 'Show ') + title().toLowerCase()"
          (click)="toggle()"
        >
          <mat-icon
            aria-hidden="true"
            class="tv-timeline-chevron"
            [class.tv-timeline-chevron--open]="expanded()"
            >keyboard_arrow_down</mat-icon
          >
        </button>
      </mat-card-header>
      @if (expanded()) {
        <mat-card-content
          class="tv-timeline-body"
          [class.tv-timeline-body--staff]="variant() === 'staff'"
          data-testid="timeline-body"
        >
          @for (evt of events(); track trackEvent($index, evt)) {
            @let staffEvt = asStaffEvent(evt);
            <div class="tv-timeline-item" [class.tv-timeline-item--staff]="staffEvt !== null">
              <div class="tv-timeline-item__head">
                <div class="tv-timeline-badges">
                  <app-status-badge [jobStatus]="evt.status" />
                  @if (staffEvt?.internalOnly) {
                    <span class="tv-internal-chip">Internal Only</span>
                  }
                </div>
                <span class="tv-timeline-time">{{ evt.changedAt | shopDateTime }}</span>
              </div>
              @if (evt.note) {
                <p class="tv-timeline-note">{{ evt.note }}</p>
              }
              @if (staffEvt) {
                <span class="tv-timeline-actor">
                  {{ staffEvt.eventType }} · {{ staffEvt.actorType }}
                  @if (staffEvt.updatedByName) {
                    ({{ staffEvt.updatedByName }})
                  }
                </span>
              }
            </div>
          }
        </mat-card-content>
      }
    </mat-card>
  `,
  styleUrl: './timeline-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TimelineCardComponent {
  readonly title = input.required<string>();
  readonly events = input.required<ReadonlyArray<TimelineEntry>>();
  readonly variant = input<'public' | 'staff'>('public');
  readonly resetKey = input<string | number | null>(null);

  protected readonly expanded = signal<boolean>(false);
  private previousResetKey: string | number | null | undefined = undefined;

  constructor() {
    effect(() => {
      const nextKey = this.resetKey();
      if (this.previousResetKey !== undefined && nextKey !== this.previousResetKey) {
        untracked(() => this.expanded.set(false));
      }
      this.previousResetKey = nextKey;
    });
  }

  protected toggle(): void {
    this.expanded.update((open) => !open);
  }

  protected asStaffEvent(evt: TimelineEntry): JobTimelineEventDto | null {
    return this.variant() === 'staff' ? (evt as JobTimelineEventDto) : null;
  }

  protected trackEvent(index: number, evt: TimelineEntry): string | number {
    return this.asStaffEvent(evt)?.id ?? index;
  }
}
