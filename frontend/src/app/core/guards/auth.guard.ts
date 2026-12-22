import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Role } from '../models';
import { AppConfigService, AuthService, NotificationService } from '../services';

function evaluateStaffAuth(authService: AuthService, router: Router, config: AppConfigService): boolean | UrlTree {
  if (authService.isAuthenticated()) {
    return true;
  }
  return router.createUrlTree([config.routes.loginRoute]);
}

function evaluateRole(
  authService: AuthService,
  router: Router,
  config: AppConfigService,
  notifications: NotificationService,
  allowedRoles: Role[],
): boolean | UrlTree {
  if (!authService.isAuthenticated()) {
    return router.createUrlTree([config.routes.loginRoute]);
  }
  if (authService.hasAnyRole(allowedRoles)) {
    return true;
  }
  notifications.error('Access denied: your account role cannot open that screen.');
  return router.createUrlTree([authService.defaultLandingRoute()]);
}

function evaluateUnauthenticatedOnly(authService: AuthService, router: Router): boolean | UrlTree {
  if (!authService.isAuthenticated()) {
    return true;
  }
  return router.createUrlTree([authService.defaultLandingRoute()]);
}

export const staffAuthGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  const router = inject(Router);
  const config = inject(AppConfigService);

  const pending = authService.getPendingRestore();
  if (!pending) {
    return evaluateStaffAuth(authService, router, config);
  }
  return pending.then(() => evaluateStaffAuth(authService, router, config));
};

export function roleGuard(...allowedRoles: Role[]): CanActivateFn {
  return () => {
    const authService = inject(AuthService);
    const router = inject(Router);
    const config = inject(AppConfigService);
    const notifications = inject(NotificationService);

    const pending = authService.getPendingRestore();
    if (!pending) {
      return evaluateRole(authService, router, config, notifications, allowedRoles);
    }
    return pending.then(() => evaluateRole(authService, router, config, notifications, allowedRoles));
  };
}

export const unauthenticatedOnlyGuard: CanActivateFn = () => {
  const authService = inject(AuthService);
  const router = inject(Router);

  const pending = authService.getPendingRestore();
  if (!pending) {
    return evaluateUnauthenticatedOnly(authService, router);
  }
  return pending.then(() => evaluateUnauthenticatedOnly(authService, router));
};
