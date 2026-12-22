import { provideHttpClient, withInterceptors, withXsrfConfiguration } from '@angular/common/http';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { MAT_DATE_LOCALE, provideNativeDateAdapter } from '@angular/material/core';
import { provideRouter, withComponentInputBinding, withInMemoryScrolling } from '@angular/router';
import { environment } from '../environments/environment';
import { routes } from './app.routes';
import { authInterceptor, errorInterceptor, loadingInterceptor } from './core/interceptors';
import { APP_ENVIRONMENT, AuthService, NAV_LINKS, SHELL_ROUTES } from './core/services';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideNativeDateAdapter(),
    { provide: MAT_DATE_LOCALE, useValue: 'en-IN' },
    provideRouter(
      routes,
      withComponentInputBinding(),
      withInMemoryScrolling({
        anchorScrolling: 'enabled',
        scrollPositionRestoration: 'enabled',
      }),
    ),
    provideHttpClient(
      withXsrfConfiguration({
        cookieName: 'XSRF-TOKEN',
        headerName: 'X-XSRF-TOKEN',
      }),
      withInterceptors([loadingInterceptor, errorInterceptor, authInterceptor]),
    ),
    provideAppInitializer(() => inject(AuthService).restoreSession()),
    { provide: APP_ENVIRONMENT, useValue: environment },
    {
      provide: SHELL_ROUTES,
      useValue: {
        homeRoute: '/',
        loginRoute: '/login',
        customerDefaultRoute: '/my-requests',
        adminDefaultRoute: '/dashboard',
        technicianDefaultRoute: '/workbench',
      },
    },
    {
      provide: NAV_LINKS,
      useValue: [
        { label: 'Track Repair', route: '/track', icon: 'track_changes', visibility: 'GUEST_ONLY' },
        { label: 'Sign In / Register', route: '/login', icon: 'login', visibility: 'GUEST_ONLY' },
        { label: 'My Requests', route: '/my-requests', icon: 'list_alt', visibility: 'CUSTOMER' },
        {
          label: 'Book Repair',
          route: '/book',
          icon: 'home_repair_service',
          visibility: 'CUSTOMER',
        },
        { label: 'Track Repair', route: '/track', icon: 'track_changes', visibility: 'CUSTOMER' },
        { label: 'Workbench', route: '/workbench', icon: 'engineering', visibility: 'TECHNICIAN' },
        { label: 'Dashboard', route: '/dashboard', icon: 'dashboard', visibility: 'ADMIN' },
        {
          label: 'Book for Customer',
          route: '/job-cards/new',
          icon: 'add_call',
          visibility: 'ADMIN',
        },
        { label: 'Inventory', route: '/inventory', icon: 'inventory_2', visibility: 'ADMIN' },
      ],
    },
  ],
};
