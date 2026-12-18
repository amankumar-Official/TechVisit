import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ApiErrorResponse } from '../models';

@Injectable({ providedIn: 'root' })
export class NotificationService {
  private readonly snackBar = inject(MatSnackBar);

  success(message: string, durationMs = 4000): void {
    this.snackBar.open(message, 'Dismiss', {
      duration: durationMs,
      horizontalPosition: 'end',
      verticalPosition: 'bottom',
      panelClass: ['tv-snackbar-success'],
    });
  }

  info(message: string, durationMs = 4000): void {
    this.snackBar.open(message, 'Close', {
      duration: durationMs,
      horizontalPosition: 'end',
      verticalPosition: 'bottom',
    });
  }

  error(message: string, durationMs = 5500): void {
    this.snackBar.open(message, 'Dismiss', {
      duration: durationMs,
      horizontalPosition: 'end',
      verticalPosition: 'bottom',
      panelClass: ['tv-snackbar-error'],
    });
  }

  extractErrorMessage(err: unknown, fallback = 'Request could not be completed. Please try again.'): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 0) {
        return 'Unable to reach TechVisit server. Check your connection and try again.';
      }
      const apiErr = this.parseApiError(err.error);
      if (apiErr?.message) {
        return apiErr.message;
      }
      if (typeof err.error === 'string' && err.error.trim().length > 0 && !err.error.trim().startsWith('<')) {
        return err.error.trim();
      }
      if (err.message) {
        return err.message;
      }
    }
    return fallback;
  }

  extractFieldErrors(err: unknown): Record<string, string> {
    if (!(err instanceof HttpErrorResponse)) {
      return {};
    }
    const apiErr = this.parseApiError(err.error);
    return apiErr?.fieldErrors ?? {};
  }

  private parseApiError(payload: unknown): Partial<ApiErrorResponse> | null {
    if (payload && typeof payload === 'object') {
      return payload as Partial<ApiErrorResponse>;
    }
    if (typeof payload === 'string') {
      try {
        const parsed = JSON.parse(payload);
        return parsed && typeof parsed === 'object' ? (parsed as Partial<ApiErrorResponse>) : null;
      } catch {
        return null;
      }
    }
    return null;
  }
}
