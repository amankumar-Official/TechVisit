import { DeviceType, JobStatus } from './enums';
import { TechnicianRating } from './review.model';

export interface DashboardSummaryResponse {
  pendingJobs: number;
  inProgressJobs: number;
  repairedToday: number;
  lowStockPartsCount: number;
  totalRevenue: number;
  unresolvedJobs: number;
  expiredOpenJobs: number;
}

export interface TechnicianSummaryDto {
  rating?: TechnicianRating;
  id: number;
  fullName: string;
  specialty: string | null;
  active: boolean;
}

export interface RatingBucket {
  stars: number;
  count: number;
}

export interface TechnicianReviewDto {
  id: number;
  jobId: number;
  jobNumber: string;
  deviceType: DeviceType;
  deviceBrandModel: string;
  customerName: string;
  rating: number;
  comment: string;
  helpfulCount: number;
  notHelpfulCount: number;
  updatedAt: string;
}

export interface TechnicianJobDto {
  id: number;
  jobNumber: string;
  deviceType: DeviceType;
  deviceBrandModel: string;
  status: JobStatus;
  visitStart: string;
  visitEnd: string;
  totalCost: number;
}

export interface TechnicianProfileResponse {
  id: number;
  fullName: string;
  email: string;
  specialty: string | null;
  staffReference: string | null;
  active: boolean;
  createdAt: string;
  rating: TechnicianRating;
  ratingBreakdown: RatingBucket[];
  activeVisitsCount: number;
  completedJobsCount: number;
  unresolvedJobsCount: number;
  reviews: TechnicianReviewDto[];
  recentJobs: TechnicianJobDto[];
}

export interface CreateTechnicianRequest {
  fullName: string;
  email: string;
  password: string;
  specialty?: string | null;
}

export interface UpdateTechnicianActiveRequest {
  active: boolean;
}

export interface CustomerLookupRequest {
  phone: string;
}

export interface CustomerDto {
  id: number;
  name: string;
  phone: string;
  email: string | null;
  createdAt: string;
}

export interface CustomerLookupResponse {
  found: boolean;
  customer: CustomerDto | null;
}
