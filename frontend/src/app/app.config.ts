import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { MAT_DATE_LOCALE, provideNativeDateAdapter } from '@angular/material/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { environment } from '../environments/environment';
import { routes } from './app.routes';
import { authInterceptor, errorInterceptor, loadingInterceptor } from './core/interceptors';
import { APP_ENVIRONMENT, NAV_LINKS, SHELL_ROUTES } from './core/services';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideNativeDateAdapter(),
    { provide: MAT_DATE_LOCALE, useValue: 'en-IN' },
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withInterceptors([loadingInterceptor, authInterceptor, errorInterceptor])),
    { provide: APP_ENVIRONMENT, useValue: environment },
    {
      provide: SHELL_ROUTES,
      useValue: {
        homeRoute: '/login',
        loginRoute: '/login',
        customerDefaultRoute: '/my-requests',
        adminDefaultRoute: '/dashboard',
        technicianDefaultRoute: '/workbench',
      },
    },
    {
      provide: NAV_LINKS,
      useValue: [
        { label: 'Sign In / Register', route: '/login', icon: 'login', visibility: 'GUEST_ONLY' },
        { label: 'Track by Code', route: '/track', icon: 'track_changes', visibility: 'GUEST_ONLY' },
        { label: 'My Requests', route: '/my-requests', icon: 'list_alt', visibility: 'CUSTOMER' },
        { label: 'Book Repair', route: '/book', icon: 'home_repair_service', visibility: 'CUSTOMER' },
        { label: 'Track by Code', route: '/track', icon: 'track_changes', visibility: 'CUSTOMER' },
        { label: 'Workbench', route: '/workbench', icon: 'engineering', visibility: 'TECHNICIAN' },
        { label: 'Dashboard', route: '/dashboard', icon: 'dashboard', visibility: 'ADMIN' },
        { label: 'New Phone Booking', route: '/job-cards/new', icon: 'add_call', visibility: 'ADMIN' },
        { label: 'Inventory', route: '/inventory', icon: 'inventory_2', visibility: 'ADMIN' },
      ],
    },
  ],
};
