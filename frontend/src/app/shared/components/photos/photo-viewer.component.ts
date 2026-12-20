import { ChangeDetectionStrategy, Component, ElementRef, signal, viewChild } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

@Component({
  selector: 'app-photo-viewer',
  standalone: true,
  imports: [MatIconModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: ` <dialog
    #viewer
    aria-label="Full-screen repair photo"
    (click)="close()"
    (close)="url.set('')"
  >
    <button type="button" aria-label="Close photo">
      <mat-icon aria-hidden="true">close</mat-icon>
    </button>
    @if (url()) {
      <img [src]="url()" alt="Enlarged device problem" />
    }
  </dialog>`,
  styles: `
    dialog {
      border: 0;
      background: #081225f7;
      width: 100vw;
      height: 100dvh;
      max-width: none;
      max-height: none;
      padding: 16px;
      margin: 0;
      cursor: zoom-out;
    }
    dialog[open] {
      display: grid;
      place-items: center;
    }
    img {
      display: block;
      width: 100%;
      height: calc(100dvh - 32px);
      object-fit: contain;
    }
    button {
      position: absolute;
      right: 16px;
      top: 16px;
      background: white;
      cursor: pointer;
      border-radius: 50%;
      padding: 10px;
      color: var(--ink);
      border: 0;
      display: grid;
      place-items: center;
    }
  `,
})
export class PhotoViewerComponent {
  private readonly viewer = viewChild.required<ElementRef<HTMLDialogElement>>('viewer');
  protected readonly url = signal('');
  open(url: string) {
    this.url.set(url);
    this.viewer().nativeElement.showModal();
  }
  close() {
    this.viewer().nativeElement.close();
  }
}
