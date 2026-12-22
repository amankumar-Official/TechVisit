import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import {
  ISSUE_OUTCOME_LABELS,
  IssueOutcome,
  JOB_STATUS_LABELS,
  JobStatus,
} from '../../../core/models';

type BadgeTone = 'neutral' | 'info' | 'warning' | 'success' | 'danger';

interface BadgeVisual {
  readonly label: string;
  readonly icon: string;
  readonly tone: BadgeTone;
}

const JOB_VISUALS: Readonly<Record<JobStatus, BadgeVisual>> = {
  OPEN: { label: JOB_STATUS_LABELS.OPEN, icon: 'schedule', tone: 'info' },
  ACCEPTED: { label: JOB_STATUS_LABELS.ACCEPTED, icon: 'event_available', tone: 'info' },
  ON_THE_WAY: { label: JOB_STATUS_LABELS.ON_THE_WAY, icon: 'directions_car', tone: 'warning' },
  ON_SITE: { label: JOB_STATUS_LABELS.ON_SITE, icon: 'location_on', tone: 'warning' },
  IN_REPAIR: { label: JOB_STATUS_LABELS.IN_REPAIR, icon: 'build', tone: 'warning' },
  WAITING_FOR_PARTS: {
    label: JOB_STATUS_LABELS.WAITING_FOR_PARTS,
    icon: 'inventory_2',
    tone: 'warning',
  },
  COMPLETED: { label: JOB_STATUS_LABELS.COMPLETED, icon: 'check_circle', tone: 'success' },
  UNRESOLVED: { label: JOB_STATUS_LABELS.UNRESOLVED, icon: 'error_outline', tone: 'danger' },
  CANCELLED: { label: JOB_STATUS_LABELS.CANCELLED, icon: 'cancel', tone: 'neutral' },
};

const OUTCOME_VISUALS: Readonly<Record<IssueOutcome, BadgeVisual>> = {
  PENDING: { label: ISSUE_OUTCOME_LABELS.PENDING, icon: 'hourglass_empty', tone: 'neutral' },
  FIXED: { label: ISSUE_OUTCOME_LABELS.FIXED, icon: 'check_circle', tone: 'success' },
  UNRESOLVED: { label: ISSUE_OUTCOME_LABELS.UNRESOLVED, icon: 'report_problem', tone: 'danger' },
};

@Component({
  selector: 'app-status-badge',
  standalone: true,
  imports: [MatIconModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="tv-badge" [class]="'tv-badge tv-badge--' + visual().tone" [attr.aria-label]="visual().label">
      <mat-icon class="tv-badge__icon" aria-hidden="true">{{ visual().icon }}</mat-icon>
      <span>{{ visual().label }}</span>
    </span>
  `,
  styles: `
    .tv-badge {
      display: inline-flex;
      align-items: center;
      gap: 5px;
      padding: 4px 10px;
      border-radius: 999px;
      font-size: 0.78rem;
      font-weight: 600;
      line-height: 1.2;
      white-space: nowrap;
      border: 1px solid transparent;
    }

    .tv-badge__icon {
      font-size: 15px;
      width: 15px;
      height: 15px;
    }

    .tv-badge--info {
      background: #e0f2fe;
      color: #075985;
      border-color: #bae6fd;
    }

    .tv-badge--warning {
      background: #fef3c7;
      color: #92400e;
      border-color: #fde68a;
    }

    .tv-badge--success {
      background: #dcfce7;
      color: #166534;
      border-color: #bbf7d0;
    }

    .tv-badge--danger {
      background: #fee2e2;
      color: #991b1b;
      border-color: #fecaca;
    }

    .tv-badge--neutral {
      background: #e2e8f0;
      color: #334155;
      border-color: #cbd5e1;
    }
  `,
})
export class StatusBadgeComponent {
  readonly jobStatus = input<JobStatus | null>(null);
  readonly issueOutcome = input<IssueOutcome | null>(null);
  readonly expired = input<boolean>(false);

  protected readonly visual = computed<BadgeVisual>(() => {
    const status = this.jobStatus();
    if (status === 'OPEN' && this.expired()) {
      return { label: 'Visit Window Missed', icon: 'event_busy', tone: 'warning' };
    }
    if (status) {
      return JOB_VISUALS[status];
    }
    const outcome = this.issueOutcome();
    if (outcome) {
      return OUTCOME_VISUALS[outcome];
    }
    return { label: 'Unknown', icon: 'help_outline', tone: 'neutral' };
  });
}
