import { PhotoViewerComponent } from './photo-viewer.component';
import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter } from '@angular/router';
import { CreatePublicBookingRequest } from '../../../core/models';
import { PublicBookingApiService } from '../../../core/services';
import { PhotoPickerComponent } from './photo-picker.component';

describe('Problem photos', () => {
  afterEach(() => vi.unstubAllGlobals());
  it('renders the full image when an asynchronous gallery request opens the viewer', async () => {
    const fixture = TestBed.createComponent(PhotoViewerComponent);
    fixture.detectChanges();
    const dialog = fixture.nativeElement.querySelector('dialog') as HTMLDialogElement;
    dialog.showModal = vi.fn();
    await Promise.resolve();
    fixture.componentInstance.open('blob:technician-preview');
    await fixture.whenStable();
    expect(dialog.showModal).toHaveBeenCalledOnce();
    expect(dialog.querySelector('img')?.getAttribute('src')).toBe('blob:technician-preview');
  });
  it('limits each group and cleans up previews on replacement, removal and exit', () => {
    const revoke = vi.fn();
    let index = 0;
    vi.stubGlobal(
      'URL',
      class extends URL {
        static override createObjectURL() {
          return 'blob:local-' + ++index;
        }
        static override revokeObjectURL(url: string) {
          revoke(url);
        }
      },
    );
    const fixture = TestBed.createComponent(PhotoPickerComponent);
    const control = new FormControl<File[]>([], { nonNullable: true });
    fixture.componentRef.setInput('control', control);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    function choose(input: HTMLInputElement, files: File[]) {
      Object.defineProperty(input, 'files', { value: files, configurable: true });
      input.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    }
    const file = new File(['png'], 'a.png', { type: 'image/png' });
    const inputs = el.querySelectorAll<HTMLInputElement>('input');
    choose(inputs[0], [
      new File(['x'], 'one.txt', { type: 'text/plain' }),
      new File([new Uint8Array(5242881)], 'big.png', { type: 'image/png' }),
    ]);
    expect(control.value.length).toBe(0);
    choose(inputs[0], [file, file, file, file]);
    expect(control.value.length).toBe(3);
    expect(el.querySelector('[role=alert]')?.textContent).toContain('up to 3');
    el.querySelector<HTMLButtonElement>('[aria-label="Replace photo 2"]')!.click();
    choose(inputs[2], [new File(['x'], 'b.jpg', { type: 'image/jpeg' })]);
    expect(control.value[1].name).toBe('b.jpg');
    el.querySelector<HTMLButtonElement>('[aria-label="Remove photo 1"]')!.click();
    expect(control.value.length).toBe(2);
    fixture.destroy();
    expect(revoke).toHaveBeenCalledTimes(4);
  });
  it('requests browser camera permission, captures a JPEG frame, and releases tracks', async () => {
    const stopTrack = vi.fn();
    const mockStream = {
      getTracks: () => [{ stop: stopTrack }],
    } as unknown as MediaStream;
    const getUserMedia = vi.fn().mockResolvedValue(mockStream);
    vi.stubGlobal('navigator', {
      mediaDevices: {
        getUserMedia,
        enumerateDevices: vi.fn().mockResolvedValue([]),
      },
    });
    let blobSeq = 0;
    vi.stubGlobal(
      'URL',
      class extends URL {
        static override createObjectURL() {
          return 'blob:camera-' + ++blobSeq;
        }
        static override revokeObjectURL() {}
      },
    );

    const fixture = TestBed.createComponent(PhotoPickerComponent);
    const control = new FormControl<File[]>([], { nonNullable: true });
    fixture.componentRef.setInput('control', control);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const cameraDialog = el.querySelector<HTMLDialogElement>('dialog.camera-dialog')!;
    cameraDialog.showModal = vi.fn(() => {
      cameraDialog.setAttribute('open', '');
    });
    cameraDialog.close = vi.fn(() => {
      cameraDialog.removeAttribute('open');
    });

    const video = el.querySelector<HTMLVideoElement>('video.camera-video')!;
    Object.defineProperty(video, 'videoWidth', { value: 640, configurable: true });
    Object.defineProperty(video, 'videoHeight', { value: 480, configurable: true });
    video.play = vi.fn().mockResolvedValue(undefined);

    const origCreateElement = document.createElement.bind(document);
    vi.spyOn(document, 'createElement').mockImplementation((tagName: string) => {
      if (tagName.toLowerCase() === 'canvas') {
        return {
          width: 0,
          height: 0,
          getContext: () => ({ drawImage: vi.fn() }),
          toBlob: (cb: (b: Blob | null) => void) =>
            cb(new Blob(['jpeg-bytes'], { type: 'image/jpeg' })),
        } as unknown as HTMLCanvasElement;
      }
      return origCreateElement(tagName);
    });

    el.querySelector<HTMLButtonElement>('[data-testid="open-camera-btn"]')!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(getUserMedia).toHaveBeenCalledWith({
      video: { facingMode: { ideal: 'environment' } },
      audio: false,
    });
    expect(cameraDialog.showModal).toHaveBeenCalledOnce();

    el.querySelector<HTMLButtonElement>('[data-testid="camera-capture-btn"]')!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(stopTrack).toHaveBeenCalled();
    el.querySelector<HTMLButtonElement>('[data-testid="camera-use-btn"]')!.click();
    fixture.detectChanges();

    expect(control.value.length).toBe(1);
    expect(control.value[0].type).toBe('image/jpeg');
    expect(cameraDialog.close).toHaveBeenCalled();
    vi.restoreAllMocks();
  });
  it('shows a clear alert when the user denies browser camera permission', async () => {
    const denied = Object.assign(new Error('Permission denied'), { name: 'NotAllowedError' });
    vi.stubGlobal('navigator', {
      mediaDevices: {
        getUserMedia: vi.fn().mockRejectedValue(denied),
      },
    });
    const fixture = TestBed.createComponent(PhotoPickerComponent);
    const control = new FormControl<File[]>([], { nonNullable: true });
    fixture.componentRef.setInput('control', control);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('[data-testid="open-camera-btn"]')!.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(control.value.length).toBe(0);
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Camera permission was denied');
  });
  it('preserves the issue index in multipart and reports actual progress', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const api = TestBed.inject(PublicBookingApiService);
    const progress = vi.fn();
    const result = vi.fn();
    const payload: CreatePublicBookingRequest = {
      name: 'Test',
      phone: '9000001001',
      deviceType: 'MOBILE',
      deviceBrandModel: 'Phone',
      reportedIssues: [
        { category: 'OTHER', symptom: 'Hot' },
        { category: 'DISPLAY_SCREEN', symptom: 'Flickering' },
      ],
      area: 'Area',
      city: 'City',
      postalCode: '560038',
      addressLine: 'Home',
      visitStart: '2026-12-20T08:30:00Z',
    };
    api
      .createRequest(
        payload,
        [[], [new File(['x'], 'screen.png', { type: 'image/png' })]],
        progress,
      )
      .subscribe(result);
    const req = http.expectOne('/api/public/requests');
    const form = req.request.body as FormData;
    expect(form.has('booking')).toBe(true);
    expect(form.has('photos_0')).toBe(false);
    expect(form.getAll('photos_1').length).toBe(1);
    req.event({ type: HttpEventType.UploadProgress, loaded: 3, total: 4 });
    expect(progress).toHaveBeenCalledWith(75);
    expect(result).not.toHaveBeenCalled();
    req.flush({ jobNumber: 'TV-2026-0001' });
    expect(result).toHaveBeenCalledTimes(1);
    http.verify();
  });
});
