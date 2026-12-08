package it.plannershop.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Only products of the current tenant (@TenantId) that are not deleted (@SQLRestriction). */
public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * Search on brand and description (in both orders) and notes.
     *
     * @param pattern       see {@link it.plannershop.common.ListQuery#likePattern(String)}
     * @param availableOnly true = only products with quantity greater than zero
     */
    @Query("""
            select p from Product p
            where (lower(concat(p.brand, ' ', p.description)) like :pattern escape '\\'
                   or lower(concat(p.description, ' ', p.brand)) like :pattern escape '\\'
                   or lower(p.notes) like :pattern escape '\\')
              and (:availableOnly = false or p.quantity > 0)
            """)
    Page<Product> search(String pattern, boolean availableOnly, Pageable pageable);

    /**
     * Takes goods out of stock (sale), in a single atomic statement: no other
     * sale can use the same pieces meanwhile. The version grows, so a product
     * form opened before the sale cannot overwrite the new quantity.
     * Native query: the tenant is passed explicitly.
     *
     * @return 1 if done, 0 if the product does not exist, is deleted or has not enough stock
     */
    @Modifying
    @Query(value = """
            UPDATE product SET quantity = quantity - :quantity, version = version + 1, updated_at = now()
            WHERE id = :id AND tenant_id = :tenantId AND deleted_at IS NULL AND quantity >= :quantity
            """, nativeQuery = true)
    int takeFromStock(long id, long tenantId, int quantity);

    /** Puts goods back in stock (cancelled sale), also if the product has been deleted meanwhile. */
    @Modifying
    @Query(value = """
            UPDATE product SET quantity = quantity + :quantity, version = version + 1, updated_at = now()
            WHERE id = :id AND tenant_id = :tenantId
            """, nativeQuery = true)
    int putBackInStock(long id, long tenantId, int quantity);
}
