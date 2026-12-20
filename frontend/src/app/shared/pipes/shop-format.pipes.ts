import { Pipe, PipeTransform } from '@angular/core';
import { DeviceType, IssueCategory } from '../../core/models';
import {
  deviceTypeLabel,
  formatInr,
  formatShopDateTime,
  formatShopWindow,
  issueCategoryLabel,
} from '../utils/formatters';

@Pipe({ name: 'inr', standalone: true })
export class InrPipe implements PipeTransform {
  transform(value: number | null | undefined): string {
    return formatInr(value);
  }
}

@Pipe({ name: 'shopDateTime', standalone: true })
export class ShopDateTimePipe implements PipeTransform {
  transform(isoUtc: string | null | undefined, timeZone = 'Asia/Kolkata'): string {
    return formatShopDateTime(isoUtc, timeZone);
  }
}

@Pipe({ name: 'shopWindow', standalone: true })
export class ShopWindowPipe implements PipeTransform {
  transform(
    startIso: string | null | undefined,
    endIso: string | null | undefined,
    timeZone = 'Asia/Kolkata',
    timeOnly = false,
  ): string {
    return formatShopWindow(startIso, endIso, timeZone, timeOnly);
  }
}

@Pipe({ name: 'deviceLabel', standalone: true })
export class DeviceLabelPipe implements PipeTransform {
  transform(value: DeviceType | null | undefined): string {
    return deviceTypeLabel(value);
  }
}

@Pipe({ name: 'issueCategoryLabel', standalone: true })
export class IssueCategoryLabelPipe implements PipeTransform {
  transform(value: IssueCategory | null | undefined): string {
    return issueCategoryLabel(value);
  }
}
