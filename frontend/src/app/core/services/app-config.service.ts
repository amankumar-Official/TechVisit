import { DOCUMENT } from '@angular/common';
import { Injectable, InjectionToken, inject } from '@angular/core';
import { environment } from '../../../environments/environment';
import { AppEnvironment } from '../../../environments/environment.model';

export interface ShellNavigationRoutes {
  readonly homeRoute: string;
  readonly loginRoute: string;
  readonly customerDefaultRoute?: string;
  readonly adminDefaultRoute: string;
  readonly technicianDefaultRoute: string;
}

export const APP_ENVIRONMENT = new InjectionToken<AppEnvironment>('APP_ENVIRONMENT', {
  providedIn: 'root',
  factory: () => environment,
});

export const SHELL_ROUTES = new InjectionToken<ShellNavigationRoutes>('SHELL_ROUTES', {
  providedIn: 'root',
  factory: () => ({
    homeRoute: '/',
    loginRoute: '/',
    customerDefaultRoute: '/',
    adminDefaultRoute: '/',
    technicianDefaultRoute: '/',
  }),
});

@Injectable({ providedIn: 'root' })
export class AppConfigService {
  private readonly env = inject(APP_ENVIRONMENT);
  private readonly doc = inject(DOCUMENT);
  readonly routes = inject(SHELL_ROUTES);

  readonly appName = this.env.appName;
  readonly shopTimeZone = this.env.shopTimeZone;
  readonly apiBaseUrl = this.normalizeBaseUrl(this.env.apiBaseUrl);

  apiUrl(path: string): string {
    const cleanPath = path.startsWith('/') ? path : `/${path}`;
    return `${this.apiBaseUrl}${cleanPath}`;
  }

  /**
   * Ensures bearer tokens are sent ONLY to the configured API origin and
   * protected path prefix, never to third-party origins, login, or public guest APIs.
   */
  isProtectedStaffApiRequest(requestUrl: string): boolean {
    const rawOrigin = this.doc?.location?.origin;
    const originBase = rawOrigin && rawOrigin !== 'null' ? rawOrigin : 'http://localhost:4200';
    let parsedTarget: URL;
    let parsedApiBase: URL;
    try {
      parsedTarget = new URL(requestUrl, originBase);
      parsedApiBase = new URL(this.apiBaseUrl, originBase);
    } catch {
      return false;
    }

    if (parsedTarget.origin !== parsedApiBase.origin) {
      return false;
    }

    const basePath = parsedApiBase.pathname.replace(/\/+$/, '');
    const targetPath = parsedTarget.pathname;
    if (targetPath !== basePath && !targetPath.startsWith(`${basePath}/`)) {
      return false;
    }

    const relativePath = targetPath.slice(basePath.length);
    if (
      relativePath === '/auth/csrf' ||
      relativePath === '/auth/login' ||
      relativePath === '/auth/refresh' ||
      relativePath === '/auth/logout' ||
      relativePath === '/auth/register' ||
      relativePath === '/auth/register/email-otp' ||
      relativePath === '/public/slots' ||
      relativePath === '/public/reviews' ||
      relativePath === '/public/track' ||
      relativePath.startsWith('/public/track/')
    ) {
      return false;
    }
    return true;
  }

  private normalizeBaseUrl(raw: string): string {
    return raw.replace(/\/+$/, '');
  }
}
