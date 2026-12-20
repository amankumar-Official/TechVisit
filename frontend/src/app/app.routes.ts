import { Routes } from '@angular/router';
import { roleGuard, unauthenticatedOnlyGuard } from './core/guards';

export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'TechVisit — Home Device Repair & Booking',
    loadComponent: () =>
      import('./features/home/home-page.component').then((m) => m.HomePageComponent),
  },
  {
    path: 'home',
    pathMatch: 'full',
    redirectTo: '',
  },
  {
    path: 'login',
    title: 'TechVisit — Sign In or Create Account',
    canActivate: [unauthenticatedOnlyGuard],
    loadComponent: () =>
      import('./features/auth/login-page.component').then((m) => m.LoginPageComponent),
  },
  {
    path: 'register',
    title: 'TechVisit — Create Customer Account',
    canActivate: [unauthenticatedOnlyGuard],
    data: { initialMode: 'register' },
    loadComponent: () =>
      import('./features/auth/login-page.component').then((m) => m.LoginPageComponent),
  },
  {
    path: 'my-requests',
    title: 'TechVisit — My Repair Requests',
    canActivate: [roleGuard('CUSTOMER')],
    loadComponent: () =>
      import('./features/public-track/my-requests-page.component').then(
        (m) => m.MyRequestsPageComponent,
      ),
  },
  {
    path: 'book',
    title: 'TechVisit — Book Home Repair',
    canActivate: [roleGuard('CUSTOMER')],
    loadComponent: () =>
      import('./features/booking/booking-page.component').then((m) => m.BookingPageComponent),
  },
  {
    path: 'track',
    title: 'TechVisit — Track Visit',
    loadComponent: () =>
      import('./features/public-track/track-page.component').then((m) => m.TrackPageComponent),
  },
  {
    path: 'workbench',
    title: 'TechVisit — Technician Workbench',
    canActivate: [roleGuard('TECHNICIAN')],
    loadComponent: () =>
      import('./features/workbench/workbench-page.component').then(
        (m) => m.WorkbenchPageComponent,
      ),
  },
  {
    path: 'job-cards/new',
    title: 'TechVisit — Book for Customer',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () =>
      import('./features/job-cards/admin-create-job-page.component').then(
        (m) => m.AdminCreateJobPageComponent,
      ),
  },
  {
    path: 'job-cards/:id',
    title: 'TechVisit — Job Card Details',
    canActivate: [roleGuard('ADMIN', 'TECHNICIAN')],
    loadComponent: () =>
      import('./features/job-cards/job-card-detail-page.component').then(
        (m) => m.JobCardDetailPageComponent,
      ),
  },
  {
    path: 'dashboard',
    title: 'TechVisit — Admin Dashboard',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () =>
      import('./features/dashboard/dashboard-page.component').then(
        (m) => m.DashboardPageComponent,
      ),
  },
  {
    path: 'technicians/:id',
    title: 'TechVisit — Technician Profile',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () =>
      import('./features/dashboard/technician-profile-page.component').then(
        (m) => m.TechnicianProfilePageComponent,
      ),
  },
  {
    path: 'inventory',
    title: 'TechVisit — Spare Parts Inventory',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () =>
      import('./features/inventory/inventory-page.component').then(
        (m) => m.InventoryPageComponent,
      ),
  },
  {
    path: '**',
    redirectTo: '',
  },
];
