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
  id: number;
  fullName: string;
  specialty: string | null;
  active: boolean;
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
