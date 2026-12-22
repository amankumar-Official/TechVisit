import { HttpContext, HttpContextToken } from '@angular/common/http';

export const SILENT_BACKGROUND_READ = new HttpContextToken<boolean>(() => false);
export const SKIP_GLOBAL_LOADING = new HttpContextToken<boolean>(() => false);
export const AUTH_RETRIED = new HttpContextToken<boolean>(() => false);
export const SKIP_AUTH_REFRESH = new HttpContextToken<boolean>(() => false);

export function backgroundHttpContext(silentErrors = true, skipLoading = false): HttpContext {
  return new HttpContext()
    .set(SILENT_BACKGROUND_READ, silentErrors)
    .set(SKIP_GLOBAL_LOADING, skipLoading);
}
