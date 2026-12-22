import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';
import {
  AUTH_RETRIED,
  AppConfigService,
  AuthService,
  SKIP_AUTH_REFRESH,
} from '../services';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);
  const config = inject(AppConfigService);

  const token = authService.getAccessToken();
  const isProtected = config.isProtectedStaffApiRequest(req.url);
  const outboundReq =
    token && isProtected
      ? req.clone({
          setHeaders: {
            Authorization: `Bearer ${token}`,
          },
        })
      : req;

  return next(outboundReq).pipe(
    catchError((err: unknown) => {
      if (
        !(err instanceof HttpErrorResponse) ||
        err.status !== 401 ||
        !isProtected ||
        outboundReq.context.get(AUTH_RETRIED) ||
        outboundReq.context.get(SKIP_AUTH_REFRESH) ||
        !authService.isAuthenticated()
      ) {
        return throwError(() => err);
      }

      return authService.refreshAccessToken(true).pipe(
        switchMap((refreshed) => {
          if (!refreshed) {
            return throwError(() => err);
          }
          const retriedReq = req.clone({
            setHeaders: {
              Authorization: `Bearer ${refreshed.token}`,
            },
            context: req.context.set(AUTH_RETRIED, true),
          });
          return next(retriedReq);
        }),
      );
    }),
  );
};
