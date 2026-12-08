package it.plannershop.sale;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class SaleAmountsTest {

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    @Test
    void amountWithDiscount() {
        assertThat(SaleAmounts.amountPaid(d("25.00"), 2, null, null)).isEqualByComparingTo("50.00");
        assertThat(SaleAmounts.amountPaid(d("25.00"), 2, d("10"), null)).isEqualByComparingTo("45.00");
        // 9.90 × 3 × 0.85 = 25.245 → 25.25 (half up)
        assertThat(SaleAmounts.amountPaid(d("9.90"), 3, d("15"), null)).isEqualByComparingTo("25.25");
        assertThat(SaleAmounts.amountPaid(d("9.90"), 3, d("100"), null)).isEqualByComparingTo("0.00");
    }

    @Test
    void customPriceWins() {
        assertThat(SaleAmounts.amountPaid(d("25.00"), 2, null, d("40"))).isEqualByComparingTo("40.00");
    }

    @Test
    void discountPercent() {
        assertThat(SaleAmounts.discountPercent(d("50.00"), d("40.00"))).isEqualByComparingTo("20.00");
        assertThat(SaleAmounts.discountPercent(d("30.00"), d("20.00"))).isEqualByComparingTo("33.33");
        // a price above the list is not a negative discount
        assertThat(SaleAmounts.discountPercent(d("30.00"), d("35.00"))).isEqualByComparingTo("0.00");
        // free item in the price list
        assertThat(SaleAmounts.discountPercent(d("0.00"), d("0.00"))).isEqualByComparingTo("0.00");
    }
}
