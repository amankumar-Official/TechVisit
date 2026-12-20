import { ReviewFeedComponent } from '../../shared/components/reviews/review-feed.component';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { REPAIR_DEVICES } from '../../core/models/repair-selection';
import { AuthService } from '../../core/services';
import { RepairPickerComponent } from './repair-picker.component';

@Component({
  selector: 'app-home-page',
  standalone: true,
  imports: [ReviewFeedComponent, RouterLink, MatIconModule, RepairPickerComponent],
  templateUrl: './home-page.component.html',
  styleUrls: ['./home-page.component.scss', './service-guide.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomePageComponent {
  protected readonly authService = inject(AuthService);
  protected readonly devices = REPAIR_DEVICES;
  protected readonly steps = [
    {
      icon: 'devices',
      title: 'Tell us what’s wrong',
      text: 'Choose a device and list every problem, even if you’re unsure what caused it.',
    },
    {
      icon: 'event_available',
      title: 'Choose a visit time',
      text: 'Request a two-hour window. Your visit is confirmed when a technician accepts it.',
    },
    {
      icon: 'home_repair_service',
      title: 'Approve the quote',
      text: 'The technician checks your device at home and explains the cost. Repairs start with your approval.',
    },
  ];
  protected readonly questions = [
    {
      title: 'How much will my repair cost?',
      text: 'The price depends on the work and parts needed. After the inspection, your technician will give you a quote including tax. You decide whether to go ahead.',
    },
    {
      title: 'Can I report more than one problem?',
      text: 'Yes. For example, you can report a broken screen and a charging issue on the same phone. Use a separate request for each device.',
    },
    {
      title: 'How do I know my visit is confirmed?',
      text: 'You’ll see “Visit Confirmed” in My Requests or Track Repair when a technician accepts your request. Until then, your preferred time is pending.',
    },
    {
      title: 'Can I cancel a visit?',
      text: 'Yes. Open My Requests or Track Repair and cancel before the technician sets off.',
    },
    {
      title: 'What if the technician can’t fix everything?',
      text: 'You can check the result for each problem separately in your repair details. If a part is needed, the technician can mark the repair as waiting for parts.',
    },
  ];
}
