import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CancelBookingRequest,
  CustomerPaymentRequest,
  CustomerProfileDto,
  CustomerRescheduleRequest,
  PublicTrackResponse,
} from '../models';
import { AppConfigService } from './app-config.service';
import { backgroundHttpContext } from './http-context';

@Injectable({ providedIn: 'root' })
export class CustomerBookingApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);

  getProfile(silent = false): Observable<CustomerProfileDto> {
    return this.http.get<CustomerProfileDto>(this.config.apiUrl('/customer/profile'), {
      context: backgroundHttpContext(silent, silent),
    });
  }

  listMyBookings(silent = false): Observable<PublicTrackResponse[]> {
    return this.http.get<PublicTrackResponse[]>(this.config.apiUrl('/customer/bookings'), {
      context: backgroundHttpContext(silent, silent),
    });
  }

  cancelMyBooking(jobNumber: string, payload: CancelBookingRequest): Observable<PublicTrackResponse> {
    return this.http.post<PublicTrackResponse>(
      this.config.apiUrl(`/customer/bookings/${encodeURIComponent(jobNumber.trim().toUpperCase())}/cancel`),
      payload,
    );
  }

  rescheduleMyBooking(
    jobNumber: string,
    payload: CustomerRescheduleRequest,
  ): Observable<PublicTrackResponse> {
    return this.http.patch<PublicTrackResponse>(
      this.config.apiUrl(`/customer/bookings/${encodeURIComponent(jobNumber.trim().toUpperCase())}/reschedule`),
      payload,
    );
  }

  payMyBooking(jobNumber: string, payload: CustomerPaymentRequest): Observable<PublicTrackResponse> {
    return this.http.post<PublicTrackResponse>(
      this.config.apiUrl(`/customer/bookings/${encodeURIComponent(jobNumber.trim().toUpperCase())}/pay`),
      payload,
    );
  }
}
