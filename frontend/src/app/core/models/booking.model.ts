import { DeviceType, IssueCategory, IssueOutcome, JobStatus, QuoteDecision } from './enums';

export interface CustomerProfileDto {
  fullName: string;
  phone: string;
  email: string;
}

export interface SlotOptionDto {
  visitStart: string;
  visitEnd: string;
  timeZone: string;
}

export interface CreateBookingIssueRequest {
  category: IssueCategory;
  symptom: string;
  privateDetails?: string | null;
}

export interface CreatePublicBookingRequest {
  name: string;
  phone: string;
  email?: string | null;
  deviceType: DeviceType;
  deviceBrandModel: string;
  reportedIssues: CreateBookingIssueRequest[];
  area: string;
  city: string;
  postalCode: string;
  addressLine: string;
  visitInstructions?: string | null;
  visitStart: string;
}

export interface BookingCreatedResponse {
  jobNumber: string;
  trackingCode: string;
  status: JobStatus;
  visitStart: string;
  visitEnd: string;
}

export interface CancelBookingRequest {
  reason: string;
}

export interface PublicTechnicianDto {
  displayName: string;
  staffReference: string;
}

export interface PublicIssueDto {
  issueId: string;
  category: IssueCategory;
  symptom: string;
  outcome: IssueOutcome;
  resolution: string | null;
}

export interface PublicTimelineEventDto {
  status: JobStatus;
  note: string | null;
  changedAt: string;
}

export interface PublicTrackResponse {
  jobNumber: string;
  deviceType: DeviceType;
  deviceBrandModel: string;
  status: JobStatus;
  canCancel: boolean;
  visitStart: string;
  visitEnd: string;
  technician: PublicTechnicianDto | null;
  issues: PublicIssueDto[];
  estimatedCost: number | null;
  estimateApprovedAt: string | null;
  estimateDecision: QuoteDecision | null;
  closingSummary: string | null;
  partsSubtotal: number;
  laborCharge: number;
  taxAmount: number;
  totalCost: number;
  advancePaid: number;
  balanceDue: number;
  timeline: PublicTimelineEventDto[];
  updatedAt: string;
}
