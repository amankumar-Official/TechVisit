import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { CreateSparePartRequest, SparePartResponse, UpdateSparePartRequest } from '../models';
import { AppConfigService } from './app-config.service';
import { backgroundHttpContext } from './http-context';

@Injectable({ providedIn: 'root' })
export class SparePartApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);

  list(silent = false): Observable<SparePartResponse[]> {
    return this.http.get<SparePartResponse[]>(this.config.apiUrl('/spare-parts'), {
      context: backgroundHttpContext(silent, false),
    });
  }

  create(payload: CreateSparePartRequest): Observable<SparePartResponse> {
    return this.http.post<SparePartResponse>(this.config.apiUrl('/spare-parts'), payload);
  }

  update(id: number, payload: UpdateSparePartRequest): Observable<SparePartResponse> {
    return this.http.put<SparePartResponse>(this.config.apiUrl(`/spare-parts/${id}`), payload);
  }
}
