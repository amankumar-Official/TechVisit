import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { CustomerReview, PublicReview, ReviewInput } from '../models';
import { AppConfigService } from './app-config.service';
import { AuthService } from './auth.service';
import { backgroundHttpContext } from './http-context';

@Injectable({ providedIn: 'root' })
export class ReviewApiService {
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);
  private readonly auth = inject(AuthService);

  latest() {
    const path = this.auth.isAuthenticated() ? '/reviews' : '/public/reviews';
    return this.http.get<PublicReview[]>(this.config.apiUrl(path), {
      context: backgroundHttpContext(true, true),
    });
  }

  vote(reviewId: number, helpful: boolean) {
    return this.http.post<PublicReview>(
      this.config.apiUrl(`/reviews/${encodeURIComponent(String(reviewId))}/vote`),
      { helpful },
      { context: backgroundHttpContext(true, true) },
    );
  }

  save(jobNumber: string, data: ReviewInput) {
    return this.http.put<CustomerReview>(
      this.config.apiUrl('/customer/bookings/' + encodeURIComponent(jobNumber) + '/review'),
      data,
    );
  }
}
