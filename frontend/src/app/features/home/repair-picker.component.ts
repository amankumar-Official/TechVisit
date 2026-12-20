import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { IssueCategory } from '../../core/models';
import { ISSUE_TITLES, REPAIR_DEVICES, RepairDevice } from '../../core/models/repair-selection';
import { AuthService } from '../../core/services';

@Component({
  selector: 'app-repair-picker',
  standalone: true,
  imports: [MatIconModule, RouterLink],
  templateUrl: './repair-picker.component.html',
  styleUrl: './repair-picker.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RepairPickerComponent {
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('chooser');
  protected readonly auth = inject(AuthService);
  protected readonly titles = ISSUE_TITLES;
  protected readonly current = signal(REPAIR_DEVICES[0]);
  protected readonly issues = signal<IssueCategory[]>([]);

  open(device: RepairDevice): void {
    if (device.type !== this.current().type) this.issues.set([]);
    this.current.set(device);
    this.dialog().nativeElement.showModal();
  }

  protected toggle(category: IssueCategory): void {
    this.issues.update((previous) =>
      previous.includes(category)
        ? previous.filter((value) => value !== category)
        : previous.concat(category),
    );
  }
}
