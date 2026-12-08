package it.plannershop.sale;

import java.time.Instant;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Only sales of the current tenant (@TenantId) that are not cancelled (@SQLRestriction). */
public interface SaleRepository extends JpaRepository<Sale, Long> {

    /**
     * Sales with optional filters.
     *
     * @param pattern    search on the customer's name, see {@link it.plannershop.common.ListQuery#likePattern(String)}
     * @param customerId 0 = all customers
     * @param from       sold at or after (inclusive)
     * @param to         sold before (exclusive)
     */
    @Query("""
            select s from Sale s
            where lower(s.customerName) like :pattern escape '\\'
              and (:customerId = 0 or s.customerId = :customerId)
              and s.soldAt >= :from and s.soldAt < :to
            """)
    Page<Sale> search(String pattern, long customerId, Instant from, Instant to, Pageable pageable);
}
