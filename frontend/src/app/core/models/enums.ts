export type Role = 'ADMIN' | 'TECHNICIAN' | 'CUSTOMER';

export type DeviceType = 'MOBILE' | 'LAPTOP' | 'TABLET' | 'OTHER';

export type JobStatus =
  | 'OPEN'
  | 'ACCEPTED'
  | 'ON_THE_WAY'
  | 'ON_SITE'
  | 'IN_REPAIR'
  | 'WAITING_FOR_PARTS'
  | 'COMPLETED'
  | 'UNRESOLVED'
  | 'CANCELLED';

export type IssueCategory =
  | 'POWER_BATTERY'
  | 'DISPLAY_SCREEN'
  | 'THERMAL_COOLING'
  | 'KEYBOARD_INPUT'
  | 'AUDIO_MIC'
  | 'CAMERA_SENSORS'
  | 'PORTS_CONNECTIVITY'
  | 'STORAGE_MEMORY'
  | 'SOFTWARE_OS'
  | 'PHYSICAL_DAMAGE'
  | 'OTHER';

export type IssueOutcome = 'PENDING' | 'FIXED' | 'UNRESOLVED';

export type ActorType = 'CUSTOMER' | 'ADMIN' | 'TECHNICIAN' | 'SYSTEM';

export type JobEventType =
  | 'CREATED'
  | 'ACCEPTED'
  | 'RELEASED'
  | 'RESCHEDULED'
  | 'STATUS_CHANGED'
  | 'QUOTE_RECORDED'
  | 'ISSUE_UPDATED'
  | 'PART_ADDED'
  | 'LABOR_UPDATED'
  | 'CLOSED'
  | 'CANCELLED'
  | 'TRACKING_CODE_ROTATED';

export type QuoteDecision = 'APPROVED' | 'DECLINED';

export const DEVICE_TYPE_OPTIONS: ReadonlyArray<{ value: DeviceType; label: string }> = [
  { value: 'LAPTOP', label: 'Laptop' },
  { value: 'MOBILE', label: 'Mobile Phone' },
  { value: 'TABLET', label: 'Tablet' },
  { value: 'OTHER', label: 'Other Electronics' },
];

export const ISSUE_CATEGORY_OPTIONS: ReadonlyArray<{ value: IssueCategory; label: string }> = [
  { value: 'POWER_BATTERY', label: 'Power & Battery' },
  { value: 'DISPLAY_SCREEN', label: 'Display & Screen' },
  { value: 'THERMAL_COOLING', label: 'Overheating & Cooling' },
  { value: 'KEYBOARD_INPUT', label: 'Keyboard & Trackpad / Touch' },
  { value: 'AUDIO_MIC', label: 'Speaker & Microphone' },
  { value: 'CAMERA_SENSORS', label: 'Camera & Sensors' },
  { value: 'PORTS_CONNECTIVITY', label: 'Charging Port & Wi-Fi / Connectivity' },
  { value: 'STORAGE_MEMORY', label: 'Storage & Memory' },
  { value: 'SOFTWARE_OS', label: 'OS, Boot & Software' },
  { value: 'PHYSICAL_DAMAGE', label: 'Physical / Hinge / Body Damage' },
  { value: 'OTHER', label: 'Other Issue' },
];

export const JOB_STATUS_LABELS: Readonly<Record<JobStatus, string>> = {
  OPEN: 'Awaiting Technician',
  ACCEPTED: 'Visit Confirmed',
  ON_THE_WAY: 'Technician On The Way',
  ON_SITE: 'Technician On Site',
  IN_REPAIR: 'Repair In Progress',
  WAITING_FOR_PARTS: 'Waiting For Parts',
  COMPLETED: 'Completed',
  UNRESOLVED: 'Follow-Up Needed',
  CANCELLED: 'Cancelled',
};

export const ISSUE_OUTCOME_LABELS: Readonly<Record<IssueOutcome, string>> = {
  PENDING: 'Pending Check',
  FIXED: 'Fixed',
  UNRESOLVED: 'Unresolved',
};
