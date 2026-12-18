import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatTableModule } from '@angular/material/table';
import { SparePartResponse } from '../../core/models';
import { NotificationService, SparePartApiService } from '../../core/services';
import { InrPipe } from '../../shared/pipes/shop-format.pipes';
import {
  SparePartDialogComponent,
  SparePartDialogData,
  SparePartDialogResult,
} from './spare-part-dialog.component';

@Component({
  selector: 'app-inventory-page',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatTableModule, InrPipe],
  templateUrl: './inventory-page.component.html',
  styleUrl: './inventory-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InventoryPageComponent implements OnInit {
  private readonly sparePartApi = inject(SparePartApiService);
  private readonly notifications = inject(NotificationService);
  private readonly dialog = inject(MatDialog);

  protected readonly displayedColumns = [
    'partName',
    'sku',
    'unitPrice',
    'stockQuantity',
    'lowStockThreshold',
    'status',
    'actions',
  ];

  protected readonly parts = signal<SparePartResponse[]>([]);
  protected readonly loading = signal<boolean>(false);

  ngOnInit(): void {
    this.loadParts();
  }

  loadParts(): void {
    if (this.loading()) {
      return;
    }
    this.loading.set(true);
    this.sparePartApi.list().subscribe({
      next: (list) => {
        this.loading.set(false);
        this.parts.set(list);
      },
      error: () => {
        this.loading.set(false);
      },
    });
  }

  openAddDialog(): void {
    if (this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<SparePartDialogComponent, SparePartDialogData, SparePartDialogResult>(
        SparePartDialogComponent,
        { data: { mode: 'add' } },
      )
      .afterClosed()
      .subscribe((res) => {
        if (res?.savedPart) {
          this.notifications.success(`Added ${res.savedPart.partName}.`);
          this.loadParts();
        } else {
          this.loadParts();
        }
      });
  }

  openEditDialog(part: SparePartResponse): void {
    if (this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<SparePartDialogComponent, SparePartDialogData, SparePartDialogResult>(
        SparePartDialogComponent,
        { data: { mode: 'edit', part } },
      )
      .afterClosed()
      .subscribe((res) => {
        if (res?.savedPart) {
          this.notifications.success(`Updated ${res.savedPart.partName}.`);
        }
        this.loadParts();
      });
  }

  openRestockDialog(part: SparePartResponse): void {
    if (this.dialog.openDialogs.length > 0) {
      return;
    }
    this.dialog
      .open<SparePartDialogComponent, SparePartDialogData, SparePartDialogResult>(
        SparePartDialogComponent,
        { data: { mode: 'restock', part } },
      )
      .afterClosed()
      .subscribe((res) => {
        if (res?.savedPart) {
          this.notifications.success(
            `Restocked ${res.savedPart.partName} to ${res.savedPart.stockQuantity} units.`,
          );
        }
        this.loadParts();
      });
  }

  isLowStock(part: SparePartResponse): boolean {
    return part.stockQuantity <= part.lowStockThreshold;
  }
}
