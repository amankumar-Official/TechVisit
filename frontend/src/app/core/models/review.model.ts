import { DeviceType } from './enums';

export interface TechnicianRating {
  average: number | null;
  count: number;
}

export interface ReviewInput {
  rating: number;
  comment: string;
  shareComment: boolean;
  version: number | null;
}
export interface CustomerReview extends ReviewInput {
  hidden: boolean;
  version: number;
}

export type ReviewVote = 'HELPFUL' | 'NOT_HELPFUL';

export interface PublicReview {
  id: number;
  rating: number;
  comment: string;
  deviceType: DeviceType;
  customerName: string;
  helpfulCount: number;
  notHelpfulCount: number;
  myVote?: ReviewVote | null;
  updatedAt: string;
}
