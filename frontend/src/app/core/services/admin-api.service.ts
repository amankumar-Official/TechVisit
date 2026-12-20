import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreateTechnicianRequest,
  CustomerLookupRequest,
  CustomerLookupResponse,
  DashboardSummaryResponse,
  TechnicianProfileResponse,
  TechnicianSummaryDto,
  UpdateTechnicianActiveRequest,
} from '../models';
import { AppConfigService } from './app-config.service';
import { backgroundHttpContext } from './http-context';

@Injectable({ providedIn: 'root' })
export class AdminApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);

  getDashboardSummary(silent = false): Observable<DashboardSummaryResponse> {
    return this.http.get<DashboardSummaryResponse>(this.config.apiUrl('/dashboard/summary'), {
      context: backgroundHttpContext(silent, false),
    });
  }

  listTechnicians(silent = false): Observable<TechnicianSummaryDto[]> {
    return this.http.get<TechnicianSummaryDto[]>(this.config.apiUrl('/users/technicians'), {
      context: backgroundHttpContext(silent, false),
    });
  }

  getTechnicianProfile(id: number): Observable<TechnicianProfileResponse> {
    return this.http.get<TechnicianProfileResponse>(
      this.config.apiUrl(`/users/technicians/${id}/profile`),
    );
  }

  createTechnician(payload: CreateTechnicianRequest): Observable<TechnicianSummaryDto> {
    return this.http.post<TechnicianSummaryDto>(this.config.apiUrl('/users/technicians'), payload);
  }

  updateTechnicianActive(
    id: number,
    payload: UpdateTechnicianActiveRequest,
  ): Observable<TechnicianSummaryDto> {
    return this.http.patch<TechnicianSummaryDto>(
      this.config.apiUrl(`/users/technicians/${id}/active`),
      payload,
    );
  }

  lookupCustomer(payload: CustomerLookupRequest): Observable<CustomerLookupResponse> {
    return this.http.post<CustomerLookupResponse>(this.config.apiUrl('/customers/lookup'), payload);
  }
}
