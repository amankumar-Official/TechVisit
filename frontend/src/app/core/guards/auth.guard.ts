import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Role } from '../models';
import { AppConfigService, AuthService, NotificationService } from '../services';

export const staffAuthGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  const router = inject(Router);
  const config = inject(AppConfigService);

  if (authService.isAuthenticated()) {
    return true;
  }
  return router.createUrlTree([config.routes.loginRoute]);
};

export function roleGuard(...allowedRoles: Role[]): CanActivateFn {
  return () => {
    const authService = inject(AuthService);
    const router = inject(Router);
    const config = inject(AppConfigService);
    const notifications = inject(NotificationService);

    if (!authService.isAuthenticated()) {
      return router.createUrlTree([config.routes.loginRoute]);
    }
    if (authService.hasAnyRole(allowedRoles)) {
      return true;
    }

    notifications.error('Access denied: your account role cannot open that screen.');
    return router.createUrlTree([authService.defaultLandingRoute()]);
  };
}

export const unauthenticatedOnlyGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  const router = inject(Router);

  if (!authService.isAuthenticated()) {
    return true;
  }
  return router.createUrlTree([authService.defaultLandingRoute()]);
};
