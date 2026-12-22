import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, from, switchMap, throwError } from 'rxjs';
import {
  AppConfigService,
  AuthService,
  NotificationService,
  SILENT_BACKGROUND_READ,
} from '../services';

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);
  const config = inject(AppConfigService);
  const notifications = inject(NotificationService);

  return next(req).pipe(
    catchError((err: unknown) => {
      if (!(err instanceof HttpErrorResponse)) {
        return throwError(() => err);
      }

      const isSilentRead = req.context.get(SILENT_BACKGROUND_READ);

      // Convert JSON error payloads returned inside Blob downloads (e.g., PDF invoice errors)
      if (err.error instanceof Blob && err.error.type.toLowerCase().includes('json')) {
        return from(err.error.text()).pipe(
          switchMap((text) => {
            let parsedPayload: unknown = text;
            try {
              parsedPayload = JSON.parse(text);
            } catch {
              // Keep raw text fallback
            }
            const normalizedErr = new HttpErrorResponse({
              error: parsedPayload,
              headers: err.headers,
              status: err.status,
              statusText: err.statusText,
              url: err.url ?? undefined,
            });
            handleHttpStatus(normalizedErr, req.url, isSilentRead, authService, config, notifications);
            return throwError(() => normalizedErr);
          }),
        );
      }

      handleHttpStatus(err, req.url, isSilentRead, authService, config, notifications);
      return throwError(() => err);
    }),
  );
};

function handleHttpStatus(
  err: HttpErrorResponse,
  requestUrl: string,
  isSilentRead: boolean,
  authService: AuthService,
  config: AppConfigService,
  notifications: NotificationService,
): void {
  if (err.status === 401 && config.isProtectedStaffApiRequest(requestUrl)) {
    const hadSession = authService.isAuthenticated() || authService.consumeExpiredSessionFlag();
    authService.clearSession();
    if (hadSession || !isSilentRead) {
      authService.redirectToLogin();
      notifications.error('Your session expired or is unauthorized. Please sign in again.');
    }
    return;
  }

  if (err.status === 403) {
    if (!isSilentRead) {
      notifications.error(
        notifications.extractErrorMessage(err, 'You do not have permission to perform this action.'),
      );
    }
    return;
  }

  if (!isSilentRead) {
    notifications.error(notifications.extractErrorMessage(err));
  }
}
