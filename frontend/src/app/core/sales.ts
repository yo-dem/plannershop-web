import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ProductsApi } from './products';

export type SaleLineKind = 'PRODUCT' | 'SERVICE';

/** Line of a saved sale: description and prices are those at the time of the sale. */
export interface SaleLine {
  position: number;
  kind: SaleLineKind;
  /** Id of the product or of the service. */
  itemId: number;
  description: string;
  quantity: number;
  vatRate: number;
  netPrice: number;
  grossPrice: number;
  /** Unit price of the price list. */
  salePrice: number;
  amountPaid: number;
  discountPercent: number;
}

export interface Sale {
  id: number;
  customerId: number;
  /** Name of the customer at the time of the sale. */
  customerName: string;
  soldAt: string;
  total: number;
  lines: SaleLine[];
  version: number;
  createdAt: string;
}

/** A product or service to sell: discount OR custom price (none = list price). */
export interface SaleLineRequest {
  kind: SaleLineKind;
  itemId: number;
  quantity: number;
  discountPercent: number | null;
  customPrice: number | null;
}

export interface SaleRequest {
  customerId: number;
  lines: SaleLineRequest[];
}

export const SALES_API = '/api/sales';

/** Sales: registration and cancellation change the stock, so the product lists reload too. */
@Injectable({ providedIn: 'root' })
export class SalesApi {
  private readonly http = inject(HttpClient);
  private readonly products = inject(ProductsApi);

  /** Grows at every new or cancelled sale. */
  readonly changes = signal(0);

  get(id: number): Promise<Sale> {
    return firstValueFrom(this.http.get<Sale>(`${SALES_API}/${id}`));
  }

  async create(request: SaleRequest): Promise<Sale> {
    const sale = await firstValueFrom(this.http.post<Sale>(SALES_API, request));
    this.changed();
    return sale;
  }

  async cancel(id: number): Promise<void> {
    await firstValueFrom(this.http.post<void>(`${SALES_API}/${id}/cancel`, null));
    this.changed();
  }

  private changed(): void {
    this.changes.update((n) => n + 1);
    this.products.changes.update((n) => n + 1);
  }
}

// ------------------------------------------------------- amounts (SPECIFICA §7.2)
// Same calculation as the backend (SaleAmounts), in integers: cents and
// hundredths of a percentage point. Here it is only the preview.

/** Price list amount in cents: unit price × quantity. */
export function listCents(salePriceCents: number, quantity: number): number {
  return salePriceCents * quantity;
}

/**
 * Amount to pay in cents: the custom price if given, otherwise the list amount
 * less the discount, rounded half up to the cent.
 */
export function paidCents(salePriceCents: number, quantity: number, discount: number | null, customCents: number | null): number {
  if (customCents !== null) return customCents;
  return Math.round((listCents(salePriceCents, quantity) * (10000 - (discount ?? 0))) / 10000);
}

/** Discount actually given, in hundredths of a point (0–10000): a price above the list is not a negative discount. */
export function discountHundredths(listAmount: number, paid: number): number {
  if (listAmount === 0) return 0;
  return Math.min(10000, Math.max(0, Math.round(((listAmount - paid) * 10000) / listAmount)));
}

/** "DERMALUXE Crema ×2, Pulizia viso" for the lists. */
export function saleSummary(sale: Pick<Sale, 'lines'>): string {
  return sale.lines.map((l) => (l.quantity > 1 ? `${l.description} ×${l.quantity}` : l.description)).join(', ');
}
