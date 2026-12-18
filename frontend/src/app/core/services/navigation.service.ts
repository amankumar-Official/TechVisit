import { Injectable, InjectionToken, computed, inject } from '@angular/core';
import { Role } from '../models';
import { AuthService } from './auth.service';

export type NavVisibility = 'ALL' | 'GUEST_ONLY' | 'AUTHENTICATED' | Role;

export interface ShellNavLink {
  readonly label: string;
  readonly route: string;
  readonly icon: string;
  readonly visibility: NavVisibility;
}

export const NAV_LINKS = new InjectionToken<readonly ShellNavLink[]>('NAV_LINKS', {
  providedIn: 'root',
  factory: () => [{ label: 'Workspace', route: '/', icon: 'home', visibility: 'ALL' }],
});

@Injectable({ providedIn: 'root' })
export class NavigationService {
  private readonly authService = inject(AuthService);
  private readonly configuredLinks = inject(NAV_LINKS);

  readonly visibleLinks = computed(() => {
    const role = this.authService.currentRole();
    const isAuth = this.authService.isAuthenticated();
    return this.configuredLinks.filter((link) => {
      switch (link.visibility) {
        case 'ALL':
          return true;
        case 'GUEST_ONLY':
          return !isAuth;
        case 'AUTHENTICATED':
          return isAuth;
        default:
          return role === link.visibility;
      }
    });
  });
}
