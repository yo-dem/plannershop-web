package it.plannershop.sale;

import java.math.BigDecimal;

import it.plannershop.common.ItemPrices;
import it.plannershop.common.TenantScopedEntity;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Line of a sale: a product or a service, with a snapshot of its description
 * and prices at the time of the sale (later changes to the catalog do not
 * change past sales).
 */
@Entity
@Table(name = "sale_line")
public class SaleLine extends TenantScopedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sale_id")
    private Sale sale;
    private int position;
    @Enumerated(EnumType.STRING)
    private SaleLineKind kind;
    /** Plain ids, not associations: the product or service may be deleted later. */
    private Long productId;
    private Long serviceItemId;
    private String description;
    @Embedded
    private ItemPrices prices;
    private int quantity;
    private BigDecimal amountPaid;
    private BigDecimal discountPercent;

    protected SaleLine() {
    }

    public SaleLine(SaleLineKind kind, Long itemId, String description, ItemPrices prices, int quantity,
            BigDecimal amountPaid, BigDecimal discountPercent) {
        this.kind = kind;
        this.productId = kind == SaleLineKind.PRODUCT ? itemId : null;
        this.serviceItemId = kind == SaleLineKind.SERVICE ? itemId : null;
        this.description = description;
        this.prices = prices;
        this.quantity = quantity;
        this.amountPaid = amountPaid;
        this.discountPercent = discountPercent;
    }

    void attach(Sale sale, int position) {
        this.sale = sale;
        this.position = position;
    }

    public int getPosition() {
        return position;
    }

    public SaleLineKind getKind() {
        return kind;
    }

    /** Id of the product or of the service, according to the kind. */
    public Long getItemId() {
        return kind == SaleLineKind.PRODUCT ? productId : serviceItemId;
    }

    public String getDescription() {
        return description;
    }

    public ItemPrices getPrices() {
        return prices;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getAmountPaid() {
        return amountPaid;
    }

    public BigDecimal getDiscountPercent() {
        return discountPercent;
    }
}
