package it.plannershop.sale;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import it.plannershop.common.TenantScopedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

/**
 * Sale to a customer, with its lines. Cancelling it is a soft delete: it
 * disappears from lists and statistics. See SPECIFICA §6.6 and §7.2.
 */
@Entity
@Table(name = "sale")
@SQLRestriction("deleted_at IS NULL")
@SQLDelete(sql = "UPDATE sale SET deleted_at = now() WHERE id = ? AND version = ?")
public class Sale extends TenantScopedEntity {

    private Long customerId;
    /** Snapshot of the customer's name: the sale keeps showing it even if the customer is deleted. */
    private String customerName;
    private Instant soldAt;
    private BigDecimal total;
    private Long createdBy;

    @OneToMany(mappedBy = "sale", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    @BatchSize(size = 100)
    private List<SaleLine> lines = new ArrayList<>();

    protected Sale() {
    }

    public Sale(Long customerId, String customerName, Instant soldAt, Long createdBy) {
        this.customerId = customerId;
        this.customerName = customerName;
        this.soldAt = soldAt;
        this.createdBy = createdBy;
        this.total = BigDecimal.ZERO.setScale(2);
    }

    /** Adds a line at the end and updates the total. */
    public void addLine(SaleLine line) {
        line.attach(this, lines.size() + 1);
        lines.add(line);
        total = total.add(line.getAmountPaid());
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public Instant getSoldAt() {
        return soldAt;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public List<SaleLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
