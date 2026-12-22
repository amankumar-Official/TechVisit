import { Role } from './enums';

export interface LoginRequest {
  email: string;
  password: string;
}

export interface SendEmailOtpRequest {
  email: string;
  fullName?: string;
}

export interface SendEmailOtpResponse {
  email: string;
  otpToken: string;
  expiresAt: string;
}

export interface RegisterCustomerRequest {
  fullName: string;
  phone: string;
  email: string;
  password: string;
  emailOtp: string;
  otpToken: string;
  verificationJobNumber?: string | null;
  verificationTrackingCode?: string | null;
}

export interface RegisterCustomerResponse {
  email: string;
  fullName: string;
  role: Role;
}

export interface LoginResponse {
  token: string;
  email: string;
  fullName: string;
  role: Role;
}

export interface AuthMeResponse {
  email: string;
  fullName: string;
  role: Role;
}

export interface AuthSession {
  token: string;
  email: string;
  fullName: string;
  role: Role;
}
