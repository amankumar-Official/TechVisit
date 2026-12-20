import { HttpClient } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { Subscription } from 'rxjs';
import { AppConfigService } from '../../../core/services';
import { backgroundHttpContext } from '../../../core/services/http-context';
import { PhotoViewerComponent } from './photo-viewer.component';

@Component({
  selector: 'app-photo-gallery',
  standalone: true,
  imports: [PhotoViewerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` <div class="pictures">
      @for (id of ids(); track id; let index = $index) {
        <button
          type="button"
          [attr.aria-label]="'Open repair photo ' + (index + 1)"
          [disabled]="busy()"
          (click)="open(id)"
        >
          @if (thumbnails()[id]; as url) {
            <img alt="" [src]="url" />
          } @else {
            Photo {{ index + 1 }}
          }
        </button>
      }
      @if (busy()) {
        <small role="status">Opening photo…</small>
      }
      @if (error()) {
        <small role="alert">Photo unavailable. Refresh the repair and try again.</small>
      }
    </div>
    <app-photo-viewer />`,
  styles: `
    .pictures {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
      margin: 9px 0;
    }
    button {
      cursor: zoom-in;
      width: 72px;
      height: 62px;
      border-radius: 10px;
      overflow: hidden;
      background: #edf3ff;
      border: 1px solid #d2dff0;
      padding: 0;
      font: inherit;
      color: #254998;
    }
    button:hover {
      border-color: var(--accent);
    }
    img {
      display: block;
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
    [role='alert'] {
      color: #ad2636;
    }
  `,
})
export class PhotoGalleryComponent {
  readonly ids = input.required<string[]>();
  readonly jobNumber = input.required<string>();
  protected readonly thumbnails = signal<Record<string, string>>({});
  protected readonly error = signal(false);
  protected readonly busy = signal(false);
  private readonly http = inject(HttpClient);
  private readonly config = inject(AppConfigService);
  private readonly viewer = viewChild.required(PhotoViewerComponent);
  private readonly key = computed(() => this.jobNumber() + '|' + this.ids().join(','));
  private requests = new Subscription();
  private urls: string[] = [];
  private fullUrl: string | null = null;

  constructor() {
    effect((cleanup) => {
      const [number, keys] = this.key().split('|');
      this.busy.set(false);
      this.error.set(false);
      this.thumbnails.set({});
      this.requests = new Subscription();
      for (const id of keys.split(',').filter(Boolean)) {
        this.requests.add(
          this.load(number, id, true).subscribe({
            next: (blob) => {
              const url = URL.createObjectURL(blob);
              this.urls.push(url);
              this.thumbnails.update((previous) => Object.assign({}, previous, { [id]: url }));
            },
            error: () => this.error.set(true),
          }),
        );
      }
      cleanup(() => {
        this.requests.unsubscribe();
        if (this.fullUrl) URL.revokeObjectURL(this.fullUrl);
        this.fullUrl = null;
        this.urls.forEach((url) => URL.revokeObjectURL(url));
        this.urls = [];
      });
    });
  }
  private load(number: string, id: string, thumb: boolean) {
    return this.http.get(
      this.config.apiUrl(
        '/repair-photos/' + encodeURIComponent(number) + '/' + encodeURIComponent(id),
      ),
      {
        params: { thumbnail: thumb },
        responseType: 'blob',
        context: backgroundHttpContext(true, true),
      },
    );
  }
  protected open(id: string) {
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set(false);
    this.requests.add(
      this.load(this.jobNumber(), id, false).subscribe({
        next: (blob) => {
          this.busy.set(false);
          if (this.fullUrl) URL.revokeObjectURL(this.fullUrl);
          this.fullUrl = URL.createObjectURL(blob);
          this.viewer().open(this.fullUrl);
        },
        error: () => {
          this.busy.set(false);
          this.error.set(true);
        },
      }),
    );
  }
}
