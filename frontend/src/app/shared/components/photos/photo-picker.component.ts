import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  OnDestroy,
  signal,
  viewChild,
} from '@angular/core';
import { FormControl } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { PhotoViewerComponent } from './photo-viewer.component';

interface LocalPhoto {
  file: File;
  url: string;
}

@Component({
  selector: 'app-photo-picker',
  standalone: true,
  imports: [MatIconModule, PhotoViewerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './photo-picker.component.html',
  styleUrl: './photo-picker.component.scss',
})
export class PhotoPickerComponent implements OnDestroy {
  readonly control = input.required<FormControl<File[]>>();
  protected readonly images = signal<LocalPhoto[]>([]);
  protected readonly message = signal('');
  protected readonly drag = signal(false);
  protected readonly types = 'image/jpeg,image/png,image/webp';
  protected replaceIndex: number | null = null;

  protected readonly cameraOpen = signal(false);
  protected readonly cameraBusy = signal(false);
  protected readonly cameraError = signal('');
  protected readonly capturedUrl = signal<string | null>(null);
  protected readonly multipleCameras = signal(false);
  protected readonly facingMode = signal<'environment' | 'user'>('environment');

  private readonly cameraDialog = viewChild<ElementRef<HTMLDialogElement>>('cameraDialog');
  private readonly cameraVideo = viewChild<ElementRef<HTMLVideoElement>>('cameraVideo');
  private readonly cameraFallbackInput = viewChild<ElementRef<HTMLInputElement>>('camera');

  private activeStream: MediaStream | null = null;
  private capturedFile: File | null = null;

  protected read(input: HTMLInputElement, index: number | null = null) {
    if (input.files?.length) this.add(Array.from(input.files), index);
    input.value = '';
  }

  protected drop(event: DragEvent) {
    event.preventDefault();
    this.drag.set(false);
    if (event.dataTransfer?.files.length) this.add(Array.from(event.dataTransfer.files));
  }

  protected async openCamera() {
    if (this.cameraBusy()) {
      return;
    }
    this.message.set('');
    this.cameraError.set('');
    this.clearCapturedPreview();

    if (
      typeof navigator === 'undefined' ||
      !navigator.mediaDevices ||
      typeof navigator.mediaDevices.getUserMedia !== 'function'
    ) {
      this.cameraFallbackInput()?.nativeElement.click();
      return;
    }

    await this.startLiveCamera();
  }

  protected async switchCamera() {
    if (this.cameraBusy()) {
      return;
    }
    this.facingMode.update((mode) => (mode === 'environment' ? 'user' : 'environment'));
    await this.startLiveCamera();
  }

  protected async captureFrame() {
    const video = this.cameraVideo()?.nativeElement;
    if (!video || !video.videoWidth || !video.videoHeight) {
      this.cameraError.set('Camera preview is still loading. Wait a moment and try again.');
      return;
    }

    const maxEdge = 1920;
    const scale = Math.min(1, maxEdge / Math.max(video.videoWidth, video.videoHeight));
    const width = Math.max(1, Math.round(video.videoWidth * scale));
    const height = Math.max(1, Math.round(video.videoHeight * scale));

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext('2d');
    if (!context) {
      this.cameraError.set('Could not capture photo from camera stream.');
      return;
    }
    context.drawImage(video, 0, 0, width, height);

    const blob = await new Promise<Blob | null>((resolve) =>
      canvas.toBlob(resolve, 'image/jpeg', 0.9),
    );
    if (!blob || !blob.size) {
      this.cameraError.set('Could not encode captured photo. Please try again.');
      return;
    }

    const file = new File([blob], `camera-photo-${Date.now()}.jpg`, { type: 'image/jpeg' });
    this.clearCapturedPreview();
    this.capturedFile = file;
    this.capturedUrl.set(URL.createObjectURL(file));
    this.stopStream();
  }

  protected async retake() {
    this.clearCapturedPreview();
    this.cameraError.set('');
    await this.startLiveCamera();
  }

  protected useCapturedPhoto() {
    const file = this.capturedFile;
    if (file) {
      this.add([file]);
    }
    this.closeCamera();
  }

  protected closeCamera() {
    this.stopStream();
    this.clearCapturedPreview();
    this.cameraError.set('');
    this.cameraBusy.set(false);
    this.cameraOpen.set(false);
    const dialog = this.cameraDialog()?.nativeElement;
    if (dialog?.open) {
      dialog.close();
    }
  }

  private async startLiveCamera() {
    this.stopStream();
    this.cameraBusy.set(true);
    this.cameraError.set('');

    try {
      const stream = await this.requestStream(this.facingMode());
      this.activeStream = stream;
      this.cameraOpen.set(true);

      const dialog = this.cameraDialog()?.nativeElement;
      if (dialog && !dialog.open) {
        dialog.showModal();
      }

      const video = this.cameraVideo()?.nativeElement;
      if (video) {
        video.srcObject = stream;
        await video.play().catch(() => {});
      }

      if (typeof navigator.mediaDevices.enumerateDevices === 'function') {
        const devices = await navigator.mediaDevices.enumerateDevices().catch(() => []);
        const videoInputs = devices.filter((device) => device.kind === 'videoinput');
        this.multipleCameras.set(videoInputs.length > 1);
      }
    } catch (error) {
      this.stopStream();
      const friendly = this.describeCameraError(error);
      if (this.cameraDialog()?.nativeElement.open) {
        this.cameraError.set(friendly);
      } else {
        this.message.set(friendly);
        this.closeCamera();
      }
    } finally {
      this.cameraBusy.set(false);
    }
  }

  private async requestStream(mode: 'environment' | 'user'): Promise<MediaStream> {
    try {
      return await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: mode } },
        audio: false,
      });
    } catch (err) {
      if (this.isConstraintError(err)) {
        return navigator.mediaDevices.getUserMedia({ video: true, audio: false });
      }
      throw err;
    }
  }

  private isConstraintError(err: unknown): boolean {
    const name = err && typeof err === 'object' && 'name' in err ? String(err.name) : '';
    return name === 'OverconstrainedError' || name === 'ConstraintNotSatisfiedError';
  }

  private describeCameraError(err: unknown): string {
    const name = err && typeof err === 'object' && 'name' in err ? String(err.name) : '';
    if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
      return 'Camera permission was denied. Allow camera access in your browser or use Choose photos.';
    }
    if (name === 'NotFoundError' || name === 'DevicesNotFoundError') {
      return 'No camera was found on this device. Use Choose photos instead.';
    }
    if (name === 'NotReadableError' || name === 'TrackStartError') {
      return 'Camera is currently in use by another app. Close the other app or use Choose photos.';
    }
    return 'Unable to open your camera. Check permissions or use Choose photos.';
  }

  private stopStream() {
    if (this.activeStream) {
      this.activeStream.getTracks().forEach((track) => track.stop());
      this.activeStream = null;
    }
    const video = this.cameraVideo()?.nativeElement;
    if (video) {
      video.srcObject = null;
    }
  }

  private clearCapturedPreview() {
    const existingUrl = this.capturedUrl();
    if (existingUrl) {
      URL.revokeObjectURL(existingUrl);
    }
    this.capturedUrl.set(null);
    this.capturedFile = null;
  }

  private add(files: File[], index: number | null = null) {
    const next = this.images().slice();
    this.message.set('');
    for (const file of files) {
      if (!this.types.split(',').includes(file.type) || !file.size) {
        this.message.set('Choose a JPEG, PNG or WebP photo.');
        continue;
      }
      if (file.size > 5 * 1024 * 1024) {
        this.message.set('Each photo must be 5 MB or smaller.');
        continue;
      }
      if (index === null && next.length >= 3) {
        this.message.set('You can add up to 3 photos per problem.');
        break;
      }
      const image = { file, url: URL.createObjectURL(file) };
      if (index === null) next.push(image);
      else {
        URL.revokeObjectURL(next[index].url);
        next[index] = image;
        break;
      }
    }
    this.sync(next);
  }

  protected remove(index: number) {
    const next = this.images().slice();
    const [removed] = next.splice(index, 1);
    if (removed) URL.revokeObjectURL(removed.url);
    this.message.set('');
    this.sync(next);
  }

  protected invalid(url: string) {
    const index = this.images().findIndex((file) => file.url === url);
    if (index < 0) return;
    this.remove(index);
    this.message.set('This image could not be opened. Choose another photo.');
  }

  private sync(next: LocalPhoto[]) {
    this.images.set(next);
    this.control().setValue(next.map((photo) => photo.file));
    this.control().markAsDirty();
  }

  ngOnDestroy() {
    this.stopStream();
    this.clearCapturedPreview();
    this.images().forEach((photo) => URL.revokeObjectURL(photo.url));
  }
}
