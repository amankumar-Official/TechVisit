import { HttpClient, HttpHeaders, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AcceptJobCardRequest,
  AddJobPartRequest,
  AdminBookingCreatedResponse,
  AdminCancelJobCardRequest,
  AdminCreateJobCardRequest,
  AdminRescheduleRequest,
  AvailableJobCardDto,
  CloseJobCardRequest,
  DeviceType,
  JobDetailResponse,
  JobStatus,
  JobSummaryDto,
  PageResponse,
  RecordQuoteRequest,
  ReleaseJobCardRequest,
  ReleaseJobCardResponse,
  ScheduleRevisitRequest,
  TrackingCodeRotatedResponse,
  UpdateIssueOutcomeRequest,
  UpdateJobStatusRequest,
} from '../models';
import { AppConfigService } from './app-config.service';
import { backgroundHttpContext } from './http-context';

@Injectable({ providedIn: 'root' })
export class JobCardApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);

  getAvailable(
    filters: { area?: string; deviceType?: DeviceType | ''; page?: number; size?: number } = {},
    silent = false,
  ): Observable<PageResponse<AvailableJobCardDto>> {
    let params = new HttpParams()
      .set('page', String(filters.page ?? 0))
      .set('size', String(filters.size ?? 20));
    if (filters.area?.trim()) {
      params = params.set('area', filters.area.trim());
    }
    if (filters.deviceType) {
      params = params.set('deviceType', filters.deviceType);
    }
    return this.http.get<PageResponse<AvailableJobCardDto>>(this.config.apiUrl('/job-cards/available'), {
      params,
      context: backgroundHttpContext(silent, silent),
    });
  }

  accept(id: number, payload: AcceptJobCardRequest): Observable<JobDetailResponse> {
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/accept`), payload);
  }

  list(
    filters: { status?: JobStatus | ''; search?: string; page?: number; size?: number } = {},
    silent = false,
  ): Observable<PageResponse<JobSummaryDto>> {
    let params = new HttpParams()
      .set('page', String(filters.page ?? 0))
      .set('size', String(filters.size ?? 20));
    if (filters.status) {
      params = params.set('status', filters.status);
    }
    if (filters.search?.trim()) {
      params = params.set('search', filters.search.trim());
    }
    return this.http.get<PageResponse<JobSummaryDto>>(this.config.apiUrl('/job-cards'), {
      params,
      context: backgroundHttpContext(silent, silent),
    });
  }

  getDetail(id: number, silent = false): Observable<JobDetailResponse> {
    return this.http.get<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}`), {
      context: backgroundHttpContext(silent, false),
    });
  }

  release(id: number, payload: ReleaseJobCardRequest): Observable<ReleaseJobCardResponse> {
    return this.http.post<ReleaseJobCardResponse>(this.config.apiUrl(`/job-cards/${id}/release`), payload);
  }

  updateStatus(id: number, payload: UpdateJobStatusRequest): Observable<JobDetailResponse> {
    return this.http.patch<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/status`), payload);
  }

  recordQuote(id: number, payload: RecordQuoteRequest): Observable<JobDetailResponse> {
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/quote`), payload);
  }

  updateIssueOutcome(
    id: number,
    issueId: string,
    payload: UpdateIssueOutcomeRequest,
  ): Observable<JobDetailResponse> {
    return this.http.patch<JobDetailResponse>(
      this.config.apiUrl(`/job-cards/${id}/issues/${encodeURIComponent(issueId)}`),
      payload,
    );
  }

  addPart(id: number, payload: AddJobPartRequest, idempotencyKey: string): Observable<JobDetailResponse> {
    const headers = new HttpHeaders().set('Idempotency-Key', idempotencyKey);
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/parts`), payload, {
      headers,
    });
  }

  scheduleRevisit(id: number, payload: ScheduleRevisitRequest): Observable<JobDetailResponse> {
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/revisit`), payload);
  }

  close(id: number, payload: CloseJobCardRequest): Observable<JobDetailResponse> {
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/close`), payload);
  }

  createByAdmin(payload: AdminCreateJobCardRequest): Observable<AdminBookingCreatedResponse> {
    return this.http.post<AdminBookingCreatedResponse>(this.config.apiUrl('/job-cards'), payload);
  }

  cancelByAdmin(id: number, payload: AdminCancelJobCardRequest): Observable<JobDetailResponse> {
    return this.http.post<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/cancel`), payload);
  }

  rescheduleByAdmin(id: number, payload: AdminRescheduleRequest): Observable<JobDetailResponse> {
    return this.http.patch<JobDetailResponse>(this.config.apiUrl(`/job-cards/${id}/schedule`), payload);
  }

  rotateTrackingCode(id: number): Observable<TrackingCodeRotatedResponse> {
    return this.http.post<TrackingCodeRotatedResponse>(
      this.config.apiUrl(`/job-cards/${id}/tracking-code`),
      {},
    );
  }

  downloadInvoice(id: number): Observable<HttpResponse<Blob>> {
    return this.http.get(this.config.apiUrl(`/job-cards/${id}/invoice`), {
      responseType: 'blob',
      observe: 'response',
    });
  }
}
