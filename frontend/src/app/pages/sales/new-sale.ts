import { CurrencyPipe, formatCurrency } from '@angular/common';
import { httpResource } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, numberAttribute, signal } from '@angular/core';
import { AbstractControl, FormArray, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { MatAutocompleteModule, MatAutocompleteSelectedEvent } from '@angular/material/autocomplete';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIcon } from '@angular/material/icon';
import { MatInput } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltip } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';

import { PageResponse } from '../../core/api-resource';
import { CUSTOMERS_API, Customer, CustomersApi } from '../../core/customers';
import { errorMessage, fieldErrors } from '../../core/errors';
import { LOCALE } from '../../core/i18n';
import { amountText, cents, percentHundredths } from '../../core/prices';
import { PRODUCTS_API, Product } from '../../core/products';
import { SaleLineKind, SaleRequest, SalesApi, discountHundredths, listCents, paidCents } from '../../core/sales';
import { SERVICES_API, ServiceItem } from '../../core/services';
import { Messages } from '../../core/ui/messages';
import { Notice } from '../../core/ui/notice';
import { Notifications } from '../../core/ui/notifications';

const MAX_QUANTITY = 10_000;

/** Product or service in the cart (what does not change while editing the line). */
interface CartItem {
  kind: SaleLineKind;
  itemId: number;
  description: string;
  salePriceCents: number;
  /** Pieces in stock (products only). */
  stock: number | null;
}

type PriceMode = 'discount' | 'price';

/** Fields of a cart line: quantity and either a discount % or a final price. */
function lineGroup(item: CartItem, quantity: number) {
  const max = item.stock ?? MAX_QUANTITY;
  return new FormGroup({
    quantity: new FormControl<number | null>(quantity, [
      Validators.required, Validators.min(1), Validators.max(max), Validators.pattern(/^\d+$/),
    ]),
    mode: new FormControl<PriceMode>('discount', { nonNullable: true }),
    discount: new FormControl('', { nonNullable: true, validators: (c) => parsed(c, percentHundredths, 'discount') }),
    price: new FormControl('', { nonNullable: true, validators: (c) => parsed(c, cents, 'amount') }),
  }, { validators: priceRequired });
}

type LineGroup = ReturnType<typeof lineGroup>;

function parsed(c: AbstractControl<string>, parse: (s: string) => number | null, code: string): ValidationErrors | null {
  return c.value.trim() && parse(c.value) === null ? { [code]: true } : null;
}

/** In "final price" mode the price is required. */
function priceRequired(g: AbstractControl): ValidationErrors | null {
  const price = g.get('price')!;
  const missing = g.get('mode')!.value === 'price' && !price.value.trim();
  const { required: _, ...others } = price.errors ?? {};
  price.setErrors(missing ? { ...others, required: true } : Object.keys(others).length ? others : null, { emitEvent: false });
  return null;
}

/** Percentage in hundredths → "12,5" for the field. */
function percentText(hundredths: number): string {
  return amountText(hundredths).replace(/[.,]?0+$/, '');
}

/**
 * New sale (SPECIFICA §7.2): customer, products and services in the cart with
 * a discount or a final price per line, then confirmation. The amounts shown
 * here are a preview: the backend recalculates them and takes the products out
 * of stock.
 */
@Component({
  selector: 'app-new-sale',
  imports: [
    CurrencyPipe, ReactiveFormsModule, MatAutocompleteModule, MatButton, MatButtonToggleModule, MatFormFieldModule,
    MatIcon, MatIconButton, MatInput, MatSelectModule, MatTooltip, Notice, RouterLink,
  ],
  templateUrl: './new-sale.html',
  styleUrl: './new-sale.scss',
})
export class NewSale implements OnInit {
  private readonly customersApi = inject(CustomersApi);
  private readonly sales = inject(SalesApi);
  private readonly router = inject(Router);
  private readonly notifications = inject(Notifications);

  /** ?customerId= when the sale starts from a customer. */
  readonly customerId = input(undefined, { transform: (v: unknown) => (v == null || v === '' ? undefined : numberAttribute(v)) });

  // ---------------------------------------------------------------- customer
  protected readonly customerControl = new FormControl<Customer | string>('', { nonNullable: true });
  protected readonly customer = signal<Customer | null>(null);
  private readonly customerQuery = debounced('');
  protected readonly customerOptions = httpResource<PageResponse<Customer>>(() => {
    const q = this.customerQuery.value();
    return q ? { url: CUSTOMERS_API, params: { q, size: 8 } } : undefined;
  });
  protected readonly customerName = (c: Customer | string | null) =>
    typeof c === 'string' ? c : c ? `${c.firstName} ${c.lastName}` : '';

  // ---------------------------------------------------------------- items
  protected readonly kind = signal<SaleLineKind>('SERVICE');
  /** Search text; for a moment it holds the chosen option, then it is emptied. */
  protected readonly itemControl = new FormControl<string | Product | ServiceItem>('', { nonNullable: true });
  /** The chosen item goes into the cart: the search field stays empty. */
  protected readonly noText = () => '';
  private readonly itemQuery = debounced('');
  protected readonly productOptions = httpResource<PageResponse<Product>>(() =>
    this.kind() === 'PRODUCT'
      ? { url: PRODUCTS_API, params: { q: this.itemQuery.value(), size: 8, available: 'true' } }
      : undefined,
  );
  protected readonly serviceOptions = httpResource<PageResponse<ServiceItem>>(() =>
    this.kind() === 'SERVICE' ? { url: SERVICES_API, params: { q: this.itemQuery.value(), size: 8 } } : undefined,
  );

  // ---------------------------------------------------------------- cart
  protected readonly items = signal<CartItem[]>([]);
  protected readonly lines = new FormArray<LineGroup>([]);
  /** Grows at every change of the cart fields, to recalculate the amounts. */
  private readonly edits = signal(0);

  /** Amounts of every line in cents (paid = null while the fields are not valid). */
  protected readonly amounts = computed(() => {
    this.edits();
    return this.items().map((item, i) => {
      const g = this.lines.at(i).getRawValue();
      const qty = Number.isInteger(g.quantity) && g.quantity! > 0 ? g.quantity! : 0;
      const list = listCents(item.salePriceCents, qty);
      const discount = g.discount.trim() ? percentHundredths(g.discount) : 0;
      const custom = g.mode === 'price' ? cents(g.price) : null;
      const valid = qty > 0 && discount !== null && (g.mode === 'discount' || custom !== null);
      const paid = valid ? paidCents(item.salePriceCents, qty, g.mode === 'discount' ? discount : null, custom) : null;
      return { list, paid, discount: paid !== null ? discountHundredths(list, paid) : 0 };
    });
  });
  protected readonly totals = computed(() => {
    const a = this.amounts();
    const list = a.reduce((sum, l) => sum + l.list, 0);
    const paid = a.every((l) => l.paid !== null) ? a.reduce((sum, l) => sum + l.paid!, 0) : null;
    return { list, paid, discount: paid !== null ? Math.max(0, list - paid) : 0 };
  });

  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly submitted = signal(false);

  constructor() {
    this.customerControl.valueChanges.subscribe((v) => {
      if (typeof v === 'string') {
        // Typing again: the customer chosen before is no longer selected.
        this.customer.set(null);
        this.customerQuery.set(v.trim());
      }
    });
    this.itemControl.valueChanges.subscribe((v) => {
      if (typeof v === 'string') this.itemQuery.set(v.trim());
    });
    this.lines.valueChanges.subscribe(() => this.edits.update((n) => n + 1));
  }

  async ngOnInit(): Promise<void> {
    const id = this.customerId();
    if (!id) return;
    try {
      this.chooseCustomer(await this.customersApi.get(id));
    } catch (err) {
      this.error.set(errorMessage(err));
    }
  }

  protected chooseCustomer(c: Customer): void {
    this.customer.set(c);
    this.customerControl.setValue(c, { emitEvent: false });
  }

  protected customerSelected(e: MatAutocompleteSelectedEvent): void {
    this.chooseCustomer(e.option.value as Customer);
  }

  protected setKind(kind: SaleLineKind): void {
    this.kind.set(kind);
    this.itemControl.setValue('');
  }

  protected itemSelected(e: MatAutocompleteSelectedEvent): void {
    const v = e.option.value as Product | ServiceItem;
    const item: CartItem =
      this.kind() === 'PRODUCT'
        ? { kind: 'PRODUCT', itemId: v.id, description: `${(v as Product).brand} ${(v as Product).description}`,
            salePriceCents: Math.round(v.salePrice * 100), stock: (v as Product).quantity }
        : { kind: 'SERVICE', itemId: v.id, description: (v as ServiceItem).name,
            salePriceCents: Math.round(v.salePrice * 100), stock: null };
    this.add(item);
    this.itemControl.setValue('');
  }

  /** Adds the item; if it is already in the cart, one more piece on the same line. */
  private add(item: CartItem): void {
    const i = this.items().findIndex((x) => x.kind === item.kind && x.itemId === item.itemId);
    if (i < 0) {
      this.items.update((list) => [...list, item]);
      this.lines.push(lineGroup(item, 1));
      return;
    }
    const q = this.lines.at(i).controls.quantity;
    const next = (q.value ?? 0) + 1;
    if (item.stock !== null && next > item.stock) {
      this.notifications.error($localize`:@@sales.onlyInStock:Only ${item.stock}:count: in stock`);
      return;
    }
    q.setValue(next);
  }

  protected remove(i: number): void {
    this.items.update((list) => list.filter((_, j) => j !== i));
    this.lines.removeAt(i);
  }

  /** Switching mode keeps the same amount: the final price starts from the discounted amount and vice versa. */
  protected modeChanged(i: number, mode: PriceMode): void {
    const g = this.lines.at(i).controls;
    const item = this.items()[i];
    const qty = g.quantity.value ?? 0;
    if (!Number.isInteger(qty) || qty < 1) return;
    if (mode === 'price') {
      const discount = g.discount.value.trim() ? percentHundredths(g.discount.value) : 0;
      g.price.setValue(discount !== null ? amountText(paidCents(item.salePriceCents, qty, discount, null)) : '');
    } else {
      const price = cents(g.price.value);
      const discount = price !== null ? discountHundredths(listCents(item.salePriceCents, qty), price) : 0;
      g.discount.setValue(discount ? percentText(discount) : '');
    }
  }

  protected lineError(i: number, field: 'quantity' | 'discount' | 'price'): string {
    const c = this.lines.at(i).controls[field];
    if (c.hasError('server')) return c.getError('server');
    if (c.hasError('required')) return Messages.required();
    if (field === 'quantity') {
      const stock = this.items()[i].stock;
      return stock !== null && c.hasError('max')
        ? $localize`:@@sales.onlyInStock:Only ${stock}:count: in stock`
        : $localize`:@@sales.quantityError:Whole number from 1`;
    }
    if (field === 'discount') return $localize`:@@sales.discountError:From 0 to 100`;
    return $localize`:@@sales.priceError:Invalid amount`;
  }

  async save(): Promise<void> {
    this.submitted.set(true);
    this.lines.markAllAsTouched();
    const customer = this.customer();
    if (!customer || !this.items().length || this.lines.invalid) return;

    const request: SaleRequest = {
      customerId: customer.id,
      lines: this.items().map((item, i) => {
        const g = this.lines.at(i).getRawValue();
        const discount = g.mode === 'discount' && g.discount.trim() ? percentHundredths(g.discount)! : 0;
        return {
          kind: item.kind,
          itemId: item.itemId,
          quantity: g.quantity!,
          discountPercent: discount ? discount / 100 : null,
          customPrice: g.mode === 'price' ? cents(g.price)! / 100 : null,
        };
      }),
    };
    this.sending.set(true);
    this.error.set(null);
    try {
      const sale = await this.sales.create(request);
      this.notifications.success(
        $localize`:@@sales.registered:Sale registered: ${formatCurrency(sale.total, LOCALE, '€', 'EUR')}:total:`,
      );
      await this.router.navigate(['/sales'], {
        queryParams: { highlight: sale.id, ...(this.customerId() ? { customerId: customer.id } : {}) },
      });
    } catch (err) {
      this.showServerErrors(err);
    } finally {
      this.sending.set(false);
    }
  }

  /** Field errors ("lines[1].quantity") on the cart fields, the others at the top. */
  private showServerErrors(err: unknown): void {
    const fields = fieldErrors(err);
    const toControl: Record<string, 'quantity' | 'discount' | 'price'> = {
      quantity: 'quantity', discountPercent: 'discount', customPrice: 'price',
    };
    const general: string[] = [];
    for (const [field, message] of Object.entries(fields)) {
      const m = /^lines\[(\d+)\]\.(\w+)$/.exec(field);
      const control = m && toControl[m[2]] ? this.lines.at(Number(m[1]))?.controls[toControl[m[2]]] : null;
      if (control) {
        control.setErrors({ server: message });
        control.markAsTouched();
      } else {
        general.push(message);
      }
    }
    this.error.set(general.length ? general.join(' ') : Object.keys(fields).length
      ? $localize`:@@error.checkFields:Check the highlighted fields.`
      : errorMessage(err));
  }
}

/** Text that follows what the user types, after a short pause (fewer calls to the server). */
function debounced(initial: string) {
  const value = signal(initial);
  let timer: ReturnType<typeof setTimeout> | undefined;
  return {
    value: value.asReadonly(),
    set(v: string) {
      clearTimeout(timer);
      timer = setTimeout(() => value.set(v), 250);
    },
  };
}
