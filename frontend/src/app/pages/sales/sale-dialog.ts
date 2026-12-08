import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { MatButton } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIcon } from '@angular/material/icon';
import { MatProgressBar } from '@angular/material/progress-bar';
import { firstValueFrom } from 'rxjs';

import { errorMessage } from '../../core/errors';
import { Sale, SalesApi } from '../../core/sales';
import { Confirm } from '../../core/ui/confirm';
import { Notice } from '../../core/ui/notice';
import { Notifications } from '../../core/ui/notifications';

/** Result: "cancelled" if the sale has been cancelled, otherwise undefined. */
export type SaleResult = 'cancelled' | undefined;

/** Opens the detail of a sale, from which it can be cancelled. */
export async function openSale(dialog: MatDialog, id: number): Promise<SaleResult> {
  const ref = dialog.open<SaleDialog, number, SaleResult>(SaleDialog, { data: id, width: '44rem', maxWidth: '100vw' });
  return firstValueFrom(ref.afterClosed());
}

@Component({
  selector: 'app-sale-dialog',
  imports: [CurrencyPipe, DatePipe, DecimalPipe, MatButton, MatDialogModule, MatIcon, MatProgressBar, Notice],
  templateUrl: './sale-dialog.html',
  styleUrl: './sale-dialog.scss',
})
export class SaleDialog implements OnInit {
  private readonly sales = inject(SalesApi);
  private readonly ref = inject<MatDialogRef<SaleDialog, SaleResult>>(MatDialogRef);
  private readonly confirm = inject(Confirm);
  private readonly notifications = inject(Notifications);
  protected readonly id = inject<number>(MAT_DIALOG_DATA);

  protected readonly sale = signal<Sale | null>(null);
  protected readonly loading = signal(true);
  protected readonly cancelling = signal(false);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    try {
      this.sale.set(await this.sales.get(this.id));
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.loading.set(false);
    }
  }

  protected async cancelSale(): Promise<void> {
    const ok = await this.confirm.ask({
      title: $localize`:@@sales.cancelTitle:Cancel the sale?`,
      message: $localize`:@@sales.cancelMessage:The sale will no longer appear in the lists and in the statistics, and the products will go back in stock.`,
      confirm: $localize`:@@sales.cancelConfirm:Cancel the sale`,
      danger: true,
    });
    if (!ok) return;
    this.cancelling.set(true);
    try {
      await this.sales.cancel(this.id);
      this.notifications.success($localize`:@@sales.cancelled:Sale cancelled, stock restored`);
      this.ref.close('cancelled');
    } catch (err) {
      this.error.set(errorMessage(err));
      this.cancelling.set(false);
    }
  }
}
