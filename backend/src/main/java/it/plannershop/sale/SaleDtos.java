package it.plannershop.sale;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class SaleDtos {

    private SaleDtos() {
    }

    /**
     * @param salePrice unit price of the price list at the time of the sale
     * @param itemId    id of the product or of the service
     */
    public record SaleLineDto(
            int position,
            SaleLineKind kind,
            Long itemId,
            String description,
            int quantity,
            BigDecimal vatRate,
            BigDecimal netPrice,
            BigDecimal grossPrice,
            BigDecimal salePrice,
            BigDecimal amountPaid,
            BigDecimal discountPercent) {

        static SaleLineDto of(SaleLine l) {
            var p = l.getPrices();
            return new SaleLineDto(l.getPosition(), l.getKind(), l.getItemId(), l.getDescription(), l.getQuantity(),
                    p.getVatRate(), p.getNetPrice(), p.getGrossPrice(), p.getSalePrice(), l.getAmountPaid(),
                    l.getDiscountPercent());
        }
    }

    public record SaleDto(
            Long id,
            Long customerId,
            String customerName,
            Instant soldAt,
            BigDecimal total,
            List<SaleLineDto> lines,
            long version,
            Instant createdAt) {

        static SaleDto of(Sale s) {
            return new SaleDto(s.getId(), s.getCustomerId(), s.getCustomerName(), s.getSoldAt(), s.getTotal(),
                    s.getLines().stream().map(SaleLineDto::of).toList(), s.getVersion(), s.getCreatedAt());
        }
    }

    /**
     * A product or service to sell. The amount is the custom price if given,
     * otherwise the sale price × quantity less the discount (none = 0%).
     */
    public record SaleLineRequest(
            @NotNull(message = "{validation.required}") SaleLineKind kind,
            @NotNull(message = "{validation.required}") Long itemId,
            @NotNull(message = "{validation.required}") @Min(value = 1, message = "{validation.saleQuantity}")
            @Max(value = 10_000, message = "{validation.saleQuantity}") Integer quantity,
            @DecimalMin(value = "0", message = "{validation.discount}")
            @DecimalMax(value = "100", message = "{validation.discount}")
            @Digits(integer = 3, fraction = 2, message = "{validation.twoDecimals}") BigDecimal discountPercent,
            @DecimalMin(value = "0", message = "{validation.notNegative}")
            @Digits(integer = 7, fraction = 2, message = "{validation.amount}") BigDecimal customPrice) {

        /** Either a discount or a custom price, not both (error on the field "customPrice"). */
        @AssertTrue(message = "{validation.discountOrPrice}")
        boolean isCustomPrice() {
            return discountPercent == null || customPrice == null;
        }
    }

    public record SaleRequest(
            @NotNull(message = "{validation.required}") Long customerId,
            @NotEmpty(message = "{validation.saleLines}") @Size(max = 100, message = "{validation.saleLines}")
            List<@Valid @NotNull SaleLineRequest> lines) {
    }
}
