import { discountHundredths, listCents, paidCents, saleSummary } from './sales';

describe('sale amounts', () => {
  it('list amount and amount with discount, rounded half up like the backend', () => {
    expect(listCents(2500, 2)).toBe(5000);
    expect(paidCents(2500, 2, null, null)).toBe(5000);
    expect(paidCents(2500, 2, 1000, null)).toBe(4500);
    // 9.90 × 3 × 0.85 = 25.245 → 25.25
    expect(paidCents(990, 3, 1500, null)).toBe(2525);
    expect(paidCents(990, 3, 10000, null)).toBe(0);
  });

  it('the custom price wins', () => {
    expect(paidCents(2500, 2, null, 4000)).toBe(4000);
  });

  it('discount actually given', () => {
    expect(discountHundredths(5000, 4000)).toBe(2000);
    expect(discountHundredths(3000, 2000)).toBe(3333);
    expect(discountHundredths(3000, 3500)).toBe(0);
    expect(discountHundredths(0, 0)).toBe(0);
  });

  it('summary of the lines', () => {
    const line = (description: string, quantity: number) => ({ description, quantity }) as never;
    expect(saleSummary({ lines: [line('Crema', 2), line('Pulizia viso', 1)] })).toBe('Crema ×2, Pulizia viso');
  });
});
