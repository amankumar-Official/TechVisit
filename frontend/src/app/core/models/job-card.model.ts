import { CreateBookingIssueRequest } from './booking.model';
import {
  ActorType,
  DeviceType,
  IssueCategory,
  IssueOutcome,
  JobEventType,
  JobStatus,
  QuoteDecision,
} from './enums';

export interface TechnicianRefDto {
  id: number;
  displayName: string;
  staffReference: string;
  specialty: string | null;
}

export interface AvailableQueueIssueDto {
  photoIds?: string[];
  category: IssueCategory;
  symptom: string;
}

export interface AvailableJobCardDto {
  id: number;
  jobNumber: string;
  deviceType: DeviceType;
  deviceBrandModel: string;
  issues: AvailableQueueIssueDto[];
  area: string;
  city: string;
  visitStart: string;
  visitEnd: string;
  version: number;
}

export interface JobSummaryDto {
  id: number;
  jobNumber: string;
  deviceType: DeviceType;
  deviceBrandModel: string;
  status: JobStatus;
  expired?: boolean;
  canStartTravel?: boolean;
  earliestDepartureTime?: string | null;
  area: string;
  city: string;
  visitStart: string;
  visitEnd: string;
  technician: TechnicianRefDto | null;
  contactName: string | null;
  customerPhone: string | null;
  issueCount: number;
  estimatedCost: number | null;
  totalCost: number;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface JobDetailIssueDto {
  photoIds?: string[];
  issueId: string;
  category: IssueCategory;
  symptom: string;
  privateDetails: string | null;
  outcome: IssueOutcome;
  resolution: string | null;
}

export interface JobCardPartDto {
  id: number;
  sparePartId: number;
  partName: string;
  sku: string;
  quantityUsed: number;
  unitPriceAtUse: number;
  lineTotal: number;
  addedAt: string;
}

export interface JobTimelineEventDto {
  id: number;
  eventType: JobEventType;
  status: JobStatus;
  note: string | null;
  internalOnly: boolean;
  actorType: ActorType;
  updatedByName: string | null;
  changedAt: string;
}

export interface JobDetailResponse {
  id: number;
  jobNumber: string;
  status: JobStatus;
  expired?: boolean;
  canReschedule?: boolean;
  canStartTravel?: boolean;
  earliestDepartureTime?: string | null;
  deviceType: DeviceType;
  deviceBrandModel: string;
  serialOrImei: string | null;
  area: string;
  city: string;
  postalCode: string | null;
  addressLine: string | null;
  visitInstructions: string | null;
  contactName: string | null;
  customerName: string | null;
  customerPhone: string | null;
  customerEmail: string | null;
  visitStart: string;
  visitEnd: string;
  acceptedAt: string | null;
  firstDepartedAt: string | null;
  completedAt: string | null;
  technician: TechnicianRefDto | null;
  issues: JobDetailIssueDto[];
  diagnosis: string | null;
  estimatedCost: number | null;
  estimateApprovedAt: string | null;
  estimateDecision: QuoteDecision | null;
  parts: JobCardPartDto[];
  partsSubtotal: number;
  laborCharge: number;
  taxPercent: number;
  taxAmount: number;
  totalCost: number;
  advancePaid: number;
  balanceDue: number;
  closingSummary: string | null;
  timeline: JobTimelineEventDto[];
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface AcceptJobCardRequest {
  version: number;
}

export interface ReleaseJobCardRequest {
  reason?: string | null;
  version: number;
}

export interface ReleaseJobCardResponse {
  jobNumber: string;
  status: JobStatus;
}

export interface UpdateJobStatusRequest {
  status: JobStatus;
  note?: string | null;
  internalOnly?: boolean;
  laborCharge?: number | null;
  version: number;
}

export interface RecordQuoteRequest {
  diagnosis: string;
  estimatedCost: number;
  decision: QuoteDecision;
  approvalOtp?: string;
  version: number;
}

export interface UpdateIssueOutcomeRequest {
  outcome: IssueOutcome;
  resolution?: string | null;
  version: number;
}

export interface AddJobPartRequest {
  sparePartId: number;
  quantityUsed: number;
}

export interface ScheduleRevisitRequest {
  visitStart: string;
  note?: string | null;
  version: number;
}

export interface CloseJobCardRequest {
  summary: string;
  completionOtp?: string;
  version: number;
}

export interface AdminCreateJobCardRequest {
  name: string;
  phone: string;
  email?: string | null;
  deviceType: DeviceType;
  deviceBrandModel: string;
  serialOrImei?: string | null;
  reportedIssues: CreateBookingIssueRequest[];
  area: string;
  city: string;
  postalCode: string;
  addressLine: string;
  visitInstructions?: string | null;
  visitStart: string;
  advancePaid?: number | null;
  taxPercent?: number | null;
}

export interface AdminBookingCreatedResponse {
  jobId: number;
  jobNumber: string;
  trackingCode: string;
  status: JobStatus;
  visitStart: string;
  visitEnd: string;
}

export interface AdminCancelJobCardRequest {
  reason?: string | null;
  version: number;
}

export interface AdminRescheduleRequest {
  visitStart: string;
  version: number;
}

export interface TrackingCodeRotatedResponse {
  jobNumber: string;
  trackingCode: string;
}
