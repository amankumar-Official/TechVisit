import { ViewportScroller } from '@angular/common';
import { BreakpointObserver } from '@angular/cdk/layout';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { toSignal, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { map } from 'rxjs';
import {
  AppConfigService,
  AuthService,
  LoadingService,
  NavigationService,
} from './core/services';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    MatToolbarModule,
    MatSidenavModule,
    MatListModule,
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
  ],
  templateUrl: './app.html',
  styleUrl: './app.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  private readonly scroller = inject(ViewportScroller);
  private readonly breakpointObserver = inject(BreakpointObserver);

  protected readonly config = inject(AppConfigService);
  protected readonly authService = inject(AuthService);
  protected readonly loadingService = inject(LoadingService);
  protected readonly navigation = inject(NavigationService);

  protected readonly isHandset = toSignal(
    this.breakpointObserver.observe('(max-width: 768px)').pipe(map((state) => state.matches)),
    { initialValue: false },
  );

  protected readonly showStaffShell = computed(() => this.authService.isAuthenticated());
  protected readonly drawerOpened = signal(false);

  constructor() {
    this.scroller.setOffset(() => [0, this.isHandset() ? 64 : 76]);
    effect(() => {
      if (!this.showStaffShell()) {
        this.drawerOpened.set(false);
        return;
      }
      // Only depend on viewport mode and auth state so opening the mobile drawer manually
      // does not track MatDrawer._opened and get immediately reversed.
      this.drawerOpened.set(!this.isHandset());
    });
    this.authService.remoteLogout$.pipe(takeUntilDestroyed()).subscribe(() => {
      this.drawerOpened.set(false);
    });
  }

  protected toggleDrawer(): void {
    this.drawerOpened.update((open) => !open);
  }

  protected onDrawerOpenedChange(opened: boolean): void {
    this.drawerOpened.set(opened);
  }

  protected closeDrawerOnMobile(): void {
    if (this.isHandset()) {
      this.drawerOpened.set(false);
    }
  }

  protected onHomeNavClick(): void {
    this.scroller.scrollToPosition([0, 0]);
  }

  protected onMobileHomeNavClick(): void {
    this.closeDrawerOnMobile();
    this.onHomeNavClick();
  }

  protected onLogout(): void {
    if (this.authService.loggingOut()) {
      return;
    }
    this.authService.logout(true).subscribe({
      next: () => {
        this.drawerOpened.set(false);
      },
      error: () => {
        // Error toast is already surfaced by AuthService.logout; keep active session.
      },
    });
  }
}
