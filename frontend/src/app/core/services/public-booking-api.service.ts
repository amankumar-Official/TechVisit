import {
  HttpClient,
  HttpHeaders,
  HttpParams,
  HttpEventType,
  HttpResponse,
} from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap, map, filter } from 'rxjs';
import {
  BookingCreatedResponse,
  CancelBookingRequest,
  CreatePublicBookingRequest,
  PublicTrackResponse,
  SlotOptionDto,
} from '../models';
import { AppConfigService } from './app-config.service';
import { backgroundHttpContext } from './http-context';

export interface PendingTrackingHandoff {
  jobNumber: string;
  trackingCode: string;
}

@Injectable({ providedIn: 'root' })
export class PublicBookingApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);

  // One-time in-memory handoff from booking confirmation to /track without putting secrets in URLs.
  private readonly pendingTrackingSignal = signal<PendingTrackingHandoff | null>(null);

  getSlots(dateIso: string, silent = false): Observable<SlotOptionDto[]> {
    const params = new HttpParams().set('date', dateIso);
    return this.http.get<SlotOptionDto[]>(this.config.apiUrl('/public/slots'), {
      params,
      context: backgroundHttpContext(silent, silent),
    });
  }

  createRequest(
    payload: CreatePublicBookingRequest,
    photos: File[][] = [],
    progress?: (value: number) => void,
  ): Observable<BookingCreatedResponse> {
    if (photos.some((group) => group.length)) {
      const body = new FormData();
      body.append(
        'booking',
        new Blob([JSON.stringify(payload)], { type: 'application/json' }),
        'booking.json',
      );
      photos.forEach((group, index) =>
        group.forEach((file) => body.append('photos_' + index, file, file.name)),
      );
      return this.http
        .post<BookingCreatedResponse>(this.config.apiUrl('/public/requests'), body, {
          reportProgress: true,
          observe: 'events',
        })
        .pipe(
          tap((event) => {
            if (event.type === HttpEventType.UploadProgress && event.total) {
              progress?.(Math.round((event.loaded * 100) / event.total));
            }
          }),
          filter(
            (event): event is HttpResponse<BookingCreatedResponse> =>
              event.type === HttpEventType.Response,
          ),
          map((response) => {
            if (!response.body) throw new Error('Missing booking confirmation.');
            return response.body;
          }),
        );
    }
    return this.http.post<BookingCreatedResponse>(this.config.apiUrl('/public/requests'), payload);
  }

  trackBooking(
    jobNumber: string,
    trackingCode: string,
    silentBackground = false,
  ): Observable<PublicTrackResponse> {
    const headers = new HttpHeaders().set('X-Tracking-Code', trackingCode.trim());
    return this.http.get<PublicTrackResponse>(
      this.config.apiUrl(`/public/track/${encodeURIComponent(jobNumber.trim().toUpperCase())}`),
      {
        headers,
        context: backgroundHttpContext(silentBackground, silentBackground),
      },
    );
  }

  cancelBooking(
    jobNumber: string,
    trackingCode: string,
    payload: CancelBookingRequest,
  ): Observable<PublicTrackResponse> {
    const headers = new HttpHeaders().set('X-Tracking-Code', trackingCode.trim());
    return this.http.post<PublicTrackResponse>(
      this.config.apiUrl(
        `/public/track/${encodeURIComponent(jobNumber.trim().toUpperCase())}/cancel`,
      ),
      payload,
      { headers },
    );
  }

  setPendingTrackingHandoff(jobNumber: string, trackingCode: string): void {
    this.pendingTrackingSignal.set({ jobNumber, trackingCode });
  }

  consumePendingTrackingHandoff(): PendingTrackingHandoff | null {
    const current = this.pendingTrackingSignal();
    this.pendingTrackingSignal.set(null);
    return current;
  }
}
