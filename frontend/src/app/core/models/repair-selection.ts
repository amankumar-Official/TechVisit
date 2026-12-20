import { ParamMap } from '@angular/router';
import { DeviceType, IssueCategory } from './enums';

export interface RepairDevice {
  type: DeviceType;
  label: string;
  image: string;
  issues: IssueCategory[];
}

export const REPAIR_DEVICES: RepairDevice[] = [
  {
    type: 'MOBILE',
    label: 'Mobile phone',
    image: '/images/phone.svg',
    issues: [
      'DISPLAY_SCREEN',
      'POWER_BATTERY',
      'PORTS_CONNECTIVITY',
      'AUDIO_MIC',
      'CAMERA_SENSORS',
      'OTHER',
    ],
  },
  {
    type: 'LAPTOP',
    label: 'Laptop',
    image: '/images/laptop.svg',
    issues: [
      'POWER_BATTERY',
      'DISPLAY_SCREEN',
      'THERMAL_COOLING',
      'KEYBOARD_INPUT',
      'SOFTWARE_OS',
      'OTHER',
    ],
  },
  {
    type: 'TABLET',
    label: 'Tablet',
    image: '/images/tablet.svg',
    issues: [
      'DISPLAY_SCREEN',
      'POWER_BATTERY',
      'KEYBOARD_INPUT',
      'PORTS_CONNECTIVITY',
      'SOFTWARE_OS',
      'OTHER',
    ],
  },
  {
    type: 'OTHER',
    label: 'Other electronics',
    image: '/images/electronics.svg',
    issues: [
      'POWER_BATTERY',
      'AUDIO_MIC',
      'PORTS_CONNECTIVITY',
      'PHYSICAL_DAMAGE',
      'DISPLAY_SCREEN',
      'OTHER',
    ],
  },
];

export const ISSUE_TITLES: Record<IssueCategory, string> = {
  DISPLAY_SCREEN: 'Screen or display',
  POWER_BATTERY: 'Power or battery',
  PORTS_CONNECTIVITY: 'Ports or connection',
  AUDIO_MIC: 'Sound or mic',
  CAMERA_SENSORS: 'Camera or sensors',
  THERMAL_COOLING: 'Overheating',
  KEYBOARD_INPUT: 'Keys or touch input',
  SOFTWARE_OS: 'Software or startup',
  STORAGE_MEMORY: 'Storage or memory',
  PHYSICAL_DAMAGE: 'Physical damage',
  OTHER: 'Something else',
};

export function readSelection(params?: ParamMap) {
  const device = REPAIR_DEVICES.find((item) => item.type === params?.get('device'));
  if (!device || !params) return null;
  const issues = Array.from(new Set(params.getAll('issue'))).filter(
    (value): value is IssueCategory => device.issues.some((issue) => issue === value),
  );
  return { device, issues, query: { device: device.type, issue: issues } };
}
