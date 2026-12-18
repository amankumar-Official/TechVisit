export interface SparePartResponse {
  id: number;
  partName: string;
  sku: string;
  unitPrice: number;
  stockQuantity: number;
  lowStockThreshold: number;
  version: number;
}

export interface CreateSparePartRequest {
  partName: string;
  sku: string;
  unitPrice: number;
  stockQuantity: number;
  lowStockThreshold?: number | null;
}

export interface UpdateSparePartRequest {
  partName: string;
  sku: string;
  unitPrice: number;
  stockQuantity: number;
  lowStockThreshold: number;
  version: number;
}
