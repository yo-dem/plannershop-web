package it.plannershop.sale;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Amount of a sale line and its discount (SPECIFICA §7.2). The frontend repeats
 * the calculation for the preview; the backend is authoritative.
 */
public final class SaleAmounts {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private SaleAmounts() {
    }

    /** Price list amount: {@code salePrice × quantity}. */
    public static BigDecimal listAmount(BigDecimal salePrice, int quantity) {
        return salePrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Amount paid: the custom price if given, otherwise
     * {@code round(salePrice × quantity × (1 − discount/100), 2)}.
     */
    public static BigDecimal amountPaid(BigDecimal salePrice, int quantity, BigDecimal discountPercent,
            BigDecimal customPrice) {
        if (customPrice != null) {
            return customPrice.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal discount = discountPercent != null ? discountPercent : BigDecimal.ZERO;
        return listAmount(salePrice, quantity)
                .multiply(HUNDRED.subtract(discount))
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    /**
     * Discount actually given: {@code (list − paid) / list × 100}, between 0 and
     * 100 (a custom price above the list price is not a negative discount).
     */
    public static BigDecimal discountPercent(BigDecimal listAmount, BigDecimal amountPaid) {
        if (listAmount.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal d = listAmount.subtract(amountPaid).multiply(HUNDRED).divide(listAmount, 2, RoundingMode.HALF_UP);
        return d.max(BigDecimal.ZERO.setScale(2)).min(HUNDRED.setScale(2));
    }
}
