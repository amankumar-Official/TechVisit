import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { TechnicianProfileResponse } from '../../core/models';
import { AdminApiService, NotificationService } from '../../core/services';
import { StatusBadgeComponent } from '../../shared/components';
import {
  DeviceLabelPipe,
  InrPipe,
  ShopDateTimePipe,
  ShopWindowPipe,
} from '../../shared/pipes/shop-format.pipes';
import { ratingLabel } from '../../shared/utils/formatters';

@Component({
  selector: 'app-technician-profile-page',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatDividerModule,
    MatIconModule,
    StatusBadgeComponent,
    DeviceLabelPipe,
    InrPipe,
    ShopDateTimePipe,
    ShopWindowPipe,
  ],
  templateUrl: './technician-profile-page.component.html',
  styleUrl: './technician-profile-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TechnicianProfilePageComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly adminApi = inject(AdminApiService);
  private readonly notifications = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly starRange = [1, 2, 3, 4, 5] as const;
  protected readonly profile = signal<TechnicianProfileResponse | null>(null);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly toggling = signal(false);

  private technicianId = 0;

  ngOnInit(): void {
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const rawId = params.get('id');
      const parsedId = Number(rawId);
      if (!Number.isInteger(parsedId) || parsedId <= 0) {
        this.technicianId = 0;
        this.profile.set(null);
        this.errorMessage.set('Invalid technician reference.');
        return;
      }
      this.technicianId = parsedId;
      this.loadProfile();
    });
  }

  loadProfile(): void {
    if (!this.technicianId) {
      return;
    }
    this.errorMessage.set(null);
    this.adminApi.getTechnicianProfile(this.technicianId).subscribe({
      next: (data) => this.profile.set(data),
      error: (err) => {
        this.errorMessage.set(
          this.notifications.extractErrorMessage(err, 'Could not load technician profile.'),
        );
      },
    });
  }

  toggleActive(): void {
    const current = this.profile();
    if (!current || this.toggling()) {
      return;
    }
    this.toggling.set(true);
    this.adminApi.updateTechnicianActive(current.id, { active: !current.active }).subscribe({
      next: (updated) => {
        this.toggling.set(false);
        this.notifications.success(
          `${updated.fullName} is now ${updated.active ? 'active' : 'inactive'}.`,
        );
        this.loadProfile();
      },
      error: () => {
        this.toggling.set(false);
      },
    });
  }

  protected ratingLabel(rating: number): string {
    return ratingLabel(rating);
  }

  protected barPercent(count: number, total: number): number {
    if (!total) {
      return 0;
    }
    return Math.round((count / total) * 100);
  }
}
