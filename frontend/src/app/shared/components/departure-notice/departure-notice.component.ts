import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { JobStatus } from '../../../core/models';
import { ShopDateTimePipe, ShopWindowPipe } from '../../pipes/shop-format.pipes';

export interface DepartureGateState {
  readonly waiting: boolean;
  readonly canStartNow: boolean;
  readonly earliestIso: string | null;
  readonly leadMinutes: number;
  readonly earliestTimeLabel: string;
  readonly remainingLabel: string;
}

function plural(value: number, unit: string): string {
  return `${value} ${unit}${value === 1 ? '' : 's'}`;
}

export function formatRemainingDuration(diffMs: number): string {
  const totalSeconds = Math.max(0, Math.ceil(diffMs / 1000));
  if (totalSeconds <= 0) {
    return '0 seconds';
  }
  if (totalSeconds >= 3600) {
    const hours = Math.floor(totalSeconds / 3600);
    const mins = Math.floor((totalSeconds % 3600) / 60);
    return mins > 0 ? `${plural(hours, 'hour')} ${plural(mins, 'minute')}` : plural(hours, 'hour');
  }
  if (totalSeconds >= 60) {
    const mins = Math.floor(totalSeconds / 60);
    const secs = totalSeconds % 60;
    if (mins >= 5 || secs === 0) {
      return plural(mins, 'minute');
    }
    return `${plural(mins, 'minute')} ${plural(secs, 'second')}`;
  }
  return plural(totalSeconds, 'second');
}

export function computeDepartureGate(
  status: JobStatus | null | undefined,
  visitStart: string | null | undefined,
  earliestDepartureTime: string | null | undefined,
  canStartTravelFlag: boolean | undefined,
  nowMs: number,
  timeZone = 'Asia/Kolkata',
): DepartureGateState {
  if (status !== 'ACCEPTED') {
    return {
      waiting: false,
      canStartNow: false,
      earliestIso: earliestDepartureTime ?? null,
      leadMinutes: 0,
      earliestTimeLabel: '',
      remainingLabel: '',
    };
  }

  const earliestMs = earliestDepartureTime ? Date.parse(earliestDepartureTime) : NaN;
  const visitStartMs = visitStart ? Date.parse(visitStart) : NaN;

  if (Number.isFinite(earliestMs)) {
    const waiting = nowMs < earliestMs;
    const leadMinutes =
      Number.isFinite(visitStartMs) && visitStartMs >= earliestMs
        ? Math.round((visitStartMs - earliestMs) / 60_000)
        : 60;
    const earliestTimeLabel = new Intl.DateTimeFormat('en-US', {
      timeZone,
      hour: 'numeric',
      minute: '2-digit',
      hour12: true,
    }).format(new Date(earliestMs));
    return {
      waiting,
      canStartNow: !waiting,
      earliestIso: earliestDepartureTime ?? null,
      leadMinutes,
      earliestTimeLabel,
      remainingLabel: waiting ? formatRemainingDuration(earliestMs - nowMs) : '',
    };
  }

  if (canStartTravelFlag === false) {
    return {
      waiting: true,
      canStartNow: false,
      earliestIso: null,
      leadMinutes: 60,
      earliestTimeLabel: 'scheduled departure time',
      remainingLabel: 'shortly before your visit',
    };
  }

  return {
    waiting: false,
    canStartNow: true,
    earliestIso: null,
    leadMinutes: 0,
    earliestTimeLabel: '',
    remainingLabel: '',
  };
}

@Component({
  selector: 'app-departure-notice',
  standalone: true,
  imports: [MatIconModule, ShopWindowPipe, ShopDateTimePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (gate().waiting) {
      <div class="tv-departure-notice" role="status" data-testid="departure-gate-notice">
        <mat-icon class="tv-departure-notice__icon" aria-hidden="true">schedule</mat-icon>
        <div class="tv-departure-notice__body">
          <p class="tv-departure-notice__schedule">
            Scheduled:
            @if (visitEnd(); as endIso) {
              {{ visitStart() | shopWindow: endIso }}
            } @else {
              {{ visitStart() | shopDateTime }}
            }
          </p>
          <p class="tv-departure-notice__rule">
            You can start travelling at {{ gate().earliestTimeLabel }}, {{ gate().leadMinutes }}
            minutes before your scheduled visit.
          </p>
          <p class="tv-departure-notice__countdown" data-testid="departure-countdown">
            Available in {{ gate().remainingLabel }}
          </p>
        </div>
      </div>
    }
  `,
  styles: `
    .tv-departure-notice {
      display: flex;
      align-items: flex-start;
      gap: 10px;
      padding: 10px 12px;
      border-radius: 8px;
      background: #fffbeb;
      border: 1px solid #fde68a;
      color: #92400e;
      font-size: 0.86rem;
      line-height: 1.45;
    }

    .tv-departure-notice__icon {
      flex-shrink: 0;
      margin-top: 2px;
      color: #b45309;
    }

    .tv-departure-notice__body {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .tv-departure-notice__body p {
      margin: 0;
    }

    .tv-departure-notice__schedule {
      font-weight: 600;
    }

    .tv-departure-notice__countdown {
      font-weight: 700;
      color: #78350f;
    }
  `,
})
export class DepartureNoticeComponent {
  readonly visitStart = input.required<string>();
  readonly visitEnd = input<string | null>(null);
  readonly earliestDepartureTime = input<string | null | undefined>(undefined);
  readonly canStartTravel = input<boolean | undefined>(undefined);
  readonly nowMs = input.required<number>();

  protected readonly gate = computed(() =>
    computeDepartureGate(
      'ACCEPTED',
      this.visitStart(),
      this.earliestDepartureTime(),
      this.canStartTravel(),
      this.nowMs(),
    ),
  );
}
