import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { InventoryPageComponent } from './inventory-page.component';
import { SparePartDialogComponent } from './spare-part-dialog.component';

describe('InventoryPageComponent', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [InventoryPageComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('renders red LOW STOCK badge at or below lowStockThreshold', async () => {
    const fixture = TestBed.createComponent(InventoryPageComponent);
    fixture.detectChanges();

    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 1,
        partName: 'Thermal Paste',
        sku: 'TP-01',
        unitPrice: 350.5,
        stockQuantity: 12,
        lowStockThreshold: 5,
        version: 0,
      },
      {
        id: 2,
        partName: 'USB-C Jack',
        sku: 'PWR-03',
        unitPrice: 780,
        stockQuantity: 3,
        lowStockThreshold: 5,
        version: 2,
      },
    ]);

    await fixture.whenStable();
    fixture.detectChanges();

    const badges = (fixture.nativeElement as HTMLElement).querySelectorAll('.tv-stock-badge--low');
    expect(badges.length).toBe(1);
    expect(badges[0].textContent?.trim()).toBe('LOW STOCK');
  });
});

describe('SparePartDialogComponent', () => {
  it('previews restock quantity, handles 409 by reloading live stock, and updates version before resubmit', async () => {
    const closeSpy = vi.fn();
    await TestBed.configureTestingModule({
      imports: [SparePartDialogComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: MAT_DIALOG_DATA,
          useValue: {
            mode: 'restock',
            part: {
              id: 2,
              partName: 'USB-C Jack',
              sku: 'PWR-03',
              unitPrice: 780,
              stockQuantity: 3,
              lowStockThreshold: 5,
              version: 2,
            },
          },
        },
        { provide: MatDialogRef, useValue: { close: closeSpy } },
      ],
    }).compileComponents();

    const httpMock = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(SparePartDialogComponent);
    const component = fixture.componentInstance;
    fixture.detectChanges();

    // Default unitsToAdd = 5 -> 3 + 5 = 8
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('8');
    component.form.controls.unitsToAdd.setValue(4);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('7');

    // Submit stale version 2 -> backend returns 409 -> dialog reloads live stock (now 1, version 3)
    component.submit();
    const stalePut = httpMock.expectOne('/api/spare-parts/2');
    expect(stalePut.request.body.stockQuantity).toBe(7);
    expect(stalePut.request.body.version).toBe(2);
    stalePut.flush(
      { message: 'Spare part was updated concurrently.' },
      { status: 409, statusText: 'Conflict' },
    );

    httpMock.expectOne('/api/spare-parts').flush([
      {
        id: 2,
        partName: 'USB-C Jack',
        sku: 'PWR-03',
        unitPrice: 780,
        stockQuantity: 1,
        lowStockThreshold: 5,
        version: 3,
      },
    ]);

    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('live stock is now 1, version 3');

    // Resubmitting now sends 1 + 4 = 5 with updated version 3
    component.submit();
    const freshPut = httpMock.expectOne('/api/spare-parts/2');
    expect(freshPut.request.body.stockQuantity).toBe(5);
    expect(freshPut.request.body.version).toBe(3);
    freshPut.flush({
      id: 2,
      partName: 'USB-C Jack',
      sku: 'PWR-03',
      unitPrice: 780,
      stockQuantity: 5,
      lowStockThreshold: 5,
      version: 4,
    });
    expect(closeSpy).toHaveBeenCalled();
    httpMock.verify();
  });
});
