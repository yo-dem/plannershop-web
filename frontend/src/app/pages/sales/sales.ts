import { CurrencyPipe, DatePipe } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, computed, effect, inject, input, numberAttribute, signal } from '@angular/core';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatPaginator } from '@angular/material/paginator';
import { MatProgressBar } from '@angular/material/progress-bar';
import { MatSort, MatSortHeader } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { MatTooltip } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';

import { PageResponse } from '../../core/api-resource';
import { CUSTOMERS_API, Customer } from '../../core/customers';
import { ListState } from '../../core/list-state';
import { SALES_API, Sale, SalesApi, saleSummary } from '../../core/sales';
import { Notice } from '../../core/ui/notice';
import { openSale } from './sale-dialog';

/**
 * Sales, most recent first, with search on the customer, period filter and,
 * from the customer form, the sales of one customer (?customerId=).
 */
@Component({
  selector: 'app-sales',
  imports: [
    CurrencyPipe, DatePipe, MatButton, MatChipsModule, MatFormFieldModule, MatIcon, MatIconButton, MatInput,
    MatPaginator, MatProgressBar, MatSort, MatSortHeader, MatTableModule, MatTooltip, Notice, RouterLink,
  ],
  templateUrl: './sales.html',
  styleUrl: './sales.scss',
})
export class Sales {
  private readonly salesApi = inject(SalesApi);
  private readonly dialog = inject(MatDialog);
  private readonly router = inject(Router);

  /** Query parameters (withComponentInputBinding). */
  readonly customerId = input(undefined, { transform: (v: unknown) => (v == null || v === '' ? undefined : numberAttribute(v)) });
  /** Sale to highlight, e.g. the one just registered. */
  readonly highlight = input(undefined, { transform: (v: unknown) => (v == null || v === '' ? undefined : numberAttribute(v)) });

  protected readonly columns = ['soldAt', 'customerName', 'items', 'total'];
  protected readonly list = new ListState();
  /** Period: "yyyy-mm-dd" from the date fields, empty = no limit. */
  protected readonly from = signal('');
  protected readonly to = signal('');
  protected readonly summary = saleSummary;

  protected readonly data = httpResource<PageResponse<Sale>>(() => {
    this.salesApi.changes();
    const params = this.list.params();
    const customerId = this.customerId();
    if (customerId) params['customerId'] = customerId;
    if (this.from()) params['from'] = this.from();
    if (this.to()) params['to'] = this.to();
    return { url: SALES_API, params };
  });
  protected readonly items = computed(() => this.data.value()?.items ?? []);
  protected readonly total = computed(() => this.data.value()?.total ?? 0);

  /** Customer of the filter, for the chip with the name. */
  protected readonly customer = httpResource<Customer>(() => {
    const id = this.customerId();
    return id ? `${CUSTOMERS_API}/${id}` : undefined;
  });

  constructor() {
    effect(() => {
      const id = this.highlight();
      if (id) this.list.highlighted.set(id);
    });
  }

  protected setPeriod(which: 'from' | 'to', value: string): void {
    (which === 'from' ? this.from : this.to).set(value);
    this.list.firstPage();
  }

  protected clearPeriod(): void {
    this.from.set('');
    this.to.set('');
    this.list.firstPage();
  }

  protected removeCustomerFilter(): void {
    this.router.navigate(['/sales']);
  }

  protected async open(s: Sale): Promise<void> {
    await openSale(this.dialog, s.id);
  }
}
