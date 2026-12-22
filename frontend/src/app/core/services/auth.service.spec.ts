import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EnvironmentInjector, createEnvironmentInjector } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter, Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import {
  AUTH_BROADCAST_CHANNEL,
  AuthService,
  NotificationService,
  SESSION_REFRESH_LOCK,
  SHELL_ROUTES,
} from './index';

class InMemoryBroadcastHub {
  readonly channels = new Set<InMemoryBroadcastChannel>();
  postedMessages: { channelName: string; data: unknown }[] = [];

  register(channel: InMemoryBroadcastChannel): void {
    this.channels.add(channel);
  }

  unregister(channel: InMemoryBroadcastChannel): void {
    this.channels.delete(channel);
  }

  broadcast(sender: InMemoryBroadcastChannel, data: unknown): void {
    this.postedMessages.push({ channelName: sender.name, data });
    for (const peer of this.channels) {
      if (peer !== sender && peer.name === sender.name && peer.onmessage) {
        peer.onmessage(new MessageEvent('message', { data }));
      }
    }
  }
}

class InMemoryBroadcastChannel {
  static activeHub = new InMemoryBroadcastHub();

  onmessage: ((ev: MessageEvent) => unknown) | null = null;
  closed = false;

  constructor(readonly name: string) {
    InMemoryBroadcastChannel.activeHub.register(this);
  }

  postMessage(data: unknown): void {
    if (!this.closed) {
      InMemoryBroadcastChannel.activeHub.broadcast(this, data);
    }
  }

  close(): void {
    this.closed = true;
    InMemoryBroadcastChannel.activeHub.unregister(this);
  }
}

function createExclusiveLockManager() {
  const queues = new Map<string, Promise<unknown>>();
  const requestedNames: string[] = [];
  let activeCount = 0;
  let maxConcurrent = 0;

  const lockManager = {
    request<T>(name: string, callback: () => Promise<T>): Promise<T> {
      requestedNames.push(name);
      const previous = queues.get(name) ?? Promise.resolve();
      const run = previous.catch(() => undefined).then(async () => {
        activeCount++;
        maxConcurrent = Math.max(maxConcurrent, activeCount);
        try {
          return await callback();
        } finally {
          activeCount--;
        }
      });
      queues.set(
        name,
        run.catch(() => undefined),
      );
      return run;
    },
  };

  return {
    lockManager,
    requestedNames,
    getMaxConcurrent: () => maxConcurrent,
    getActiveCount: () => activeCount,
  };
}

function flushMicrotasks(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

describe('AuthService Multi-Tab Synchronization (Web Locks & BroadcastChannel)', () => {
  let httpMock: HttpTestingController;
  let rootInjector: EnvironmentInjector;
  let notifications: NotificationService;
  const originalLocksDescriptor = Object.getOwnPropertyDescriptor(navigator, 'locks');
  const originalBroadcastChannel = globalThis.BroadcastChannel;

  beforeEach(() => {
    InMemoryBroadcastChannel.activeHub = new InMemoryBroadcastHub();
    (globalThis as unknown as { BroadcastChannel: unknown }).BroadcastChannel =
      InMemoryBroadcastChannel;

    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', children: [] },
          { path: 'login', children: [] },
          { path: 'dashboard', children: [] },
          { path: 'inventory', children: [] },
          { path: 'my-requests', children: [] },
          { path: 'workbench', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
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
      ],
    });

    httpMock = TestBed.inject(HttpTestingController);
    rootInjector = TestBed.inject(EnvironmentInjector);
    notifications = TestBed.inject(NotificationService);
  });

  afterEach(() => {
    httpMock.verify();
    if (originalLocksDescriptor) {
      Object.defineProperty(navigator, 'locks', originalLocksDescriptor);
    } else {
      Reflect.deleteProperty(navigator, 'locks');
    }
    (globalThis as unknown as { BroadcastChannel: unknown }).BroadcastChannel =
      originalBroadcastChannel;
  });

  function createTabInjector(currentUrl: string) {
    const closeAllSpy = vi.fn();
    const navigateByUrlSpy = vi.fn().mockResolvedValue(true);
    const navigateSpy = vi.fn().mockResolvedValue(true);
    const fakeRouter = {
      url: currentUrl,
      navigateByUrl: navigateByUrlSpy,
      navigate: navigateSpy,
    };
    const injector = createEnvironmentInjector(
      [
        AuthService,
        { provide: Router, useValue: fakeRouter },
        { provide: MatDialog, useValue: { closeAll: closeAllSpy } },
      ],
      rootInjector,
    );
    return {
      injector,
      authService: injector.get(AuthService),
      closeAllSpy,
      navigateByUrlSpy,
      navigateSpy,
      setUrl: (url: string) => {
        fakeRouter.url = url;
      },
    };
  }

  it('serializes concurrent multi-tab refreshes under Web Lock "techvisit-session-refresh" and releases lock on failure', async () => {
    const locks = createExclusiveLockManager();
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: locks.lockManager,
    });

    const tab1 = createTabInjector('/dashboard');
    const tab2 = createTabInjector('/inventory');
    const tab3 = createTabInjector('/workbench');

    // Simulate 3 tabs refreshing simultaneously
    const p1 = tab1.authService.restoreSession();
    const p2 = tab2.authService.restoreSession();
    const p3 = tab3.authService.restoreSession();

    await flushMicrotasks();

    // Only ONE /api/auth/refresh request should be in flight while Tab 1 holds the lock
    const req1 = httpMock.expectOne('/api/auth/refresh');
    expect(locks.getActiveCount()).toBe(1);
    expect(locks.getMaxConcurrent()).toBe(1);
    req1.flush({
      token: 'jwt-tab-1',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    await p1;
    await flushMicrotasks();

    // Once Tab 1 finishes and releases the lock, Tab 2 acquires it cleanly
    const req2 = httpMock.expectOne('/api/auth/refresh');
    expect(locks.getMaxConcurrent()).toBe(1);
    req2.flush({
      token: 'jwt-tab-2',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    await p2;
    await flushMicrotasks();

    // Finally Tab 3 acquires the lock and refreshes with the latest session
    const req3 = httpMock.expectOne('/api/auth/refresh');
    expect(locks.getMaxConcurrent()).toBe(1);
    req3.flush({
      token: 'jwt-tab-3',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    await p3;

    expect(locks.requestedNames).toEqual([
      SESSION_REFRESH_LOCK,
      SESSION_REFRESH_LOCK,
      SESSION_REFRESH_LOCK,
    ]);
    expect(tab1.authService.getAccessToken()).toBe('jwt-tab-1');
    expect(tab2.authService.getAccessToken()).toBe('jwt-tab-2');
    expect(tab3.authService.getAccessToken()).toBe('jwt-tab-3');
    expect(locks.getActiveCount()).toBe(0);

    // Failure releases the lock so subsequent refresh requests do not deadlock
    const failingRefresh = firstValueFrom(tab1.authService.refreshAccessToken(true));
    await flushMicrotasks();
    httpMock
      .expectOne('/api/auth/refresh')
      .flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });
    expect(await failingRefresh).toBeNull();
    expect(locks.getActiveCount()).toBe(0);

    const recoveryRefresh = firstValueFrom(tab2.authService.refreshAccessToken(true));
    await flushMicrotasks();
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'jwt-recovered',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });
    expect((await recoveryRefresh)?.token).toBe('jwt-recovered');

    tab1.injector.destroy();
    tab2.injector.destroy();
    tab3.injector.destroy();
  });

  it('falls back gracefully when Web Locks API is unavailable', async () => {
    Reflect.deleteProperty(navigator, 'locks');

    const tab = createTabInjector('/workbench');
    const restorePromise = tab.authService.restoreSession();
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'tech-fallback-jwt',
      email: 'tech1@techvisit.com',
      fullName: 'Rohan Verma',
      role: 'TECHNICIAN',
    });
    await restorePromise;
    expect(tab.authService.getAccessToken()).toBe('tech-fallback-jwt');

    tab.injector.destroy();
  });

  it('broadcasts confirmed LOGOUT over "techvisit-auth-channel", logs out all peer tabs without extra HTTP logout calls, and ignores failed logout', async () => {
    const locks = createExclusiveLockManager();
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: locks.lockManager,
    });
    const infoSpy = vi.spyOn(notifications, 'info');
    const errorSpy = vi.spyOn(notifications, 'error');

    const tab1 = createTabInjector('/my-requests');
    const tab2 = createTabInjector('/book');
    const tab3 = createTabInjector('/track');

    for (const tab of [tab1, tab2, tab3]) {
      tab.authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
      httpMock.expectOne('/api/auth/login').flush({
        token: 'cust-jwt',
        email: 'ananya@example.test',
        fullName: 'Ananya Sharma',
        role: 'CUSTOMER',
      });
    }

    // 1. Failed backend logout must keep ALL tabs logged in and broadcast nothing
    let logoutErrSeen = false;
    tab1.authService.logout(true).subscribe({
      error: () => {
        logoutErrSeen = true;
      },
    });
    await flushMicrotasks();
    httpMock
      .expectOne('/api/auth/logout')
      .flush({ message: 'CSRF validation failed' }, { status: 403, statusText: 'Forbidden' });
    await flushMicrotasks();

    expect(logoutErrSeen).toBe(true);
    expect(errorSpy).toHaveBeenCalledWith('CSRF validation failed');
    expect(InMemoryBroadcastChannel.activeHub.postedMessages).toHaveLength(0);
    expect(tab1.authService.isAuthenticated()).toBe(true);
    expect(tab2.authService.isAuthenticated()).toBe(true);
    expect(tab3.authService.isAuthenticated()).toBe(true);
    expect(tab2.navigateByUrlSpy).not.toHaveBeenCalled();

    // 2. Confirmed logout broadcasts LOGOUT once; peer tabs clear state, close dialogs, redirect to /login without hitting /api/auth/logout
    const confirmLogout = firstValueFrom(tab1.authService.logout(true));
    await flushMicrotasks();
    httpMock.expectOne('/api/auth/logout').flush(null);
    await confirmLogout;

    expect(InMemoryBroadcastChannel.activeHub.postedMessages).toHaveLength(1);
    expect(InMemoryBroadcastChannel.activeHub.postedMessages[0].channelName).toBe(
      AUTH_BROADCAST_CHANNEL,
    );

    expect(tab1.authService.isAuthenticated()).toBe(false);
    expect(tab2.authService.isAuthenticated()).toBe(false);
    expect(tab3.authService.isAuthenticated()).toBe(false);
    expect(tab1.closeAllSpy).toHaveBeenCalledTimes(1);
    expect(tab2.closeAllSpy).toHaveBeenCalledTimes(1);
    expect(tab3.closeAllSpy).toHaveBeenCalledTimes(1);
    expect(tab1.navigateByUrlSpy).toHaveBeenCalledWith('/login');
    expect(tab2.navigateByUrlSpy).toHaveBeenCalledWith('/login');
    expect(tab3.navigateByUrlSpy).toHaveBeenCalledWith('/login');
    expect(infoSpy).toHaveBeenCalledWith('Signed out of TechVisit.');

    // Zero additional /api/auth/logout calls from receiving tabs, and no re-broadcast loop
    httpMock.expectNone('/api/auth/logout');
    expect(InMemoryBroadcastChannel.activeHub.postedMessages).toHaveLength(1);

    // 3. Logging in again after logout works cleanly
    tab1.setUrl('/login');
    tab1.authService.login({ email: 'ananya@example.test', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'cust-jwt-relogin',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    expect(tab1.authService.isAuthenticated()).toBe(true);

    const reloginRefresh = firstValueFrom(tab1.authService.refreshAccessToken(true));
    await flushMicrotasks();
    httpMock.expectOne('/api/auth/refresh').flush({
      token: 'cust-jwt-relogin-2',
      email: 'ananya@example.test',
      fullName: 'Ananya Sharma',
      role: 'CUSTOMER',
    });
    expect((await reloginRefresh)?.token).toBe('cust-jwt-relogin-2');

    // Channel closes cleanly when injector is destroyed
    expect(InMemoryBroadcastChannel.activeHub.channels.size).toBe(3);
    tab1.injector.destroy();
    tab2.injector.destroy();
    tab3.injector.destroy();
    expect(InMemoryBroadcastChannel.activeHub.channels.size).toBe(0);
  });

  it('prevents a queued or in-flight session refresh from restoring session after remote LOGOUT arrives', async () => {
    const locks = createExclusiveLockManager();
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: locks.lockManager,
    });

    const tab1 = createTabInjector('/dashboard');
    const tab2 = createTabInjector('/job-cards/2');

    tab1.authService.login({ email: 'admin@techvisit.com', password: 'secret' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      token: 'admin-jwt',
      email: 'admin@techvisit.com',
      fullName: 'Asha Menon',
      role: 'ADMIN',
    });

    // Tab 2 starts restoring while Tab 1 initiates logout FIRST and holds the shared Web Lock
    const logoutPromise = firstValueFrom(tab1.authService.logout(true));
    const restoreTab2Promise = tab2.authService.restoreSession();

    await flushMicrotasks();

    // Tab 1 completes /api/auth/logout -> broadcasts LOGOUT -> sets Tab 2's authEpoch++ before releasing lock
    httpMock.expectOne('/api/auth/logout').flush(null);
    await logoutPromise;
    await restoreTab2Promise;

    // Tab 2 must abort refresh without even calling /api/auth/refresh (or stay logged out)
    httpMock.expectNone('/api/auth/refresh');
    expect(tab2.authService.isAuthenticated()).toBe(false);
    expect(tab2.navigateByUrlSpy).toHaveBeenCalledWith('/login');

    tab1.injector.destroy();
    tab2.injector.destroy();
  });
});
