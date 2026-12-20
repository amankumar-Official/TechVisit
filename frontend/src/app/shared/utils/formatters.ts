import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import {
  DEVICE_TYPE_OPTIONS,
  DeviceType,
  ISSUE_CATEGORY_OPTIONS,
  IssueCategory,
} from '../../core/models';

const EMAIL_LEAK_REGEX = /[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}/i;
const DIGIT_SEQ_REGEX = /(?<!\d)(?:\+?\d[\d\s().-]{8,}\d)(?!\d)/g;

const INDIAN_NUMBER_FMT = new Intl.NumberFormat('en-IN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

export function formatInr(amount: number | null | undefined): string {
  const safe = typeof amount === 'number' && Number.isFinite(amount) ? amount : 0;
  return `INR ${INDIAN_NUMBER_FMT.format(safe)}`;
}

export function formatShopDateTime(isoUtc: string | null | undefined, timeZone = 'Asia/Kolkata'): string {
  if (!isoUtc) {
    return '—';
  }
  const date = new Date(isoUtc);
  if (Number.isNaN(date.getTime())) {
    return isoUtc;
  }
  return new Intl.DateTimeFormat('en-IN', {
    timeZone,
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
    hour12: true,
  }).format(date);
}

export function formatShopWindow(
  startIso: string | null | undefined,
  endIso: string | null | undefined,
  timeZone = 'Asia/Kolkata',
  timeOnly = false,
): string {
  if (!startIso || !endIso) {
    return '—';
  }
  const start = new Date(startIso);
  const end = new Date(endIso);
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) {
    return '—';
  }
  const datePart = new Intl.DateTimeFormat('en-IN', {
    timeZone,
    weekday: 'short',
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  }).format(start);
  const timeFmt = new Intl.DateTimeFormat('en-IN', {
    timeZone,
    hour: 'numeric',
    minute: '2-digit',
    hour12: true,
  });
  const range = `${timeFmt.format(start)} – ${timeFmt.format(end)}`;
  return timeOnly ? range : `${datePart} · ${range} IST`;
}

export function shopDateIsoString(date: Date, timeZone = 'Asia/Kolkata'): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(date);
  const year = parts.find((p) => p.type === 'year')?.value ?? '2026';
  const month = parts.find((p) => p.type === 'month')?.value ?? '01';
  const day = parts.find((p) => p.type === 'day')?.value ?? '01';
  return `${year}-${month}-${day}`;
}

export function addDaysToIsoDate(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split('-').map((v) => Number(v));
  const utc = new Date(Date.UTC(y, m - 1, d + days));
  return utc.toISOString().slice(0, 10);
}

export function isoDateToLocalDate(isoDate: string | null | undefined): Date | null {
  if (!isoDate) {
    return null;
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate.trim());
  if (!match) {
    return null;
  }
  return new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
}

export function localDateToIso(date: Date | null | undefined, timeZone = 'Asia/Kolkata'): string {
  if (!date || Number.isNaN(date.getTime())) {
    return '';
  }
  return shopDateIsoString(date, timeZone);
}

export function deviceTypeLabel(type: DeviceType | null | undefined): string {
  return DEVICE_TYPE_OPTIONS.find((opt) => opt.value === type)?.label ?? (type ?? 'Unknown');
}

export function issueCategoryLabel(category: IssueCategory | null | undefined): string {
  return ISSUE_CATEGORY_OPTIONS.find((opt) => opt.value === category)?.label ?? (category ?? 'Other');
}

export function containsContactLeak(value: string | null | undefined): boolean {
  if (!value || !value.trim()) {
    return false;
  }
  if (EMAIL_LEAK_REGEX.test(value)) {
    return true;
  }
  const matches = value.match(DIGIT_SEQ_REGEX);
  if (!matches) {
    return false;
  }
  return matches.some((candidate) => candidate.replace(/\D/g, '').length >= 10);
}

export function noContactLeakValidator(): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const val = control.value;
    if (typeof val !== 'string' || !val.trim()) {
      return null;
    }
    return containsContactLeak(val) ? { contactLeak: true } : null;
  };
}

export function indianPhoneValidator(): ValidatorFn {
  const strip = /[\s\-()]+/g;
  const pattern = /^(?:0|\+?91)?[6-9]\d{9}$/;
  return (control: AbstractControl): ValidationErrors | null => {
    const raw = control.value;
    if (typeof raw !== 'string' || !raw.trim()) {
      return null;
    }
    const compact = raw.trim().replace(strip, '');
    return pattern.test(compact) ? null : { invalidIndianPhone: true };
  };
}

export function tenDigitIndianPhoneValidator(): ValidatorFn {
  const pattern = /^[6-9]\d{9}$/;
  return (control: AbstractControl): ValidationErrors | null => {
    const raw = control.value;
    if (typeof raw !== 'string' || !raw.trim()) {
      return null;
    }
    return pattern.test(raw.trim()) ? null : { invalidTenDigitPhone: true };
  };
}

const RATING_LABELS: Readonly<Record<number, string>> = {
  1: 'Needs Work',
  2: 'Fair',
  3: 'Good',
  4: 'Delightful',
  5: 'Excellent',
};

export function ratingLabel(rating: number): string {
  return RATING_LABELS[rating] ?? 'Rated';
}
