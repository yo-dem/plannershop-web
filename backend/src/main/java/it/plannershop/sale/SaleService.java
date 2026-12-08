package it.plannershop.sale;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.plannershop.common.ApiException;
import it.plannershop.common.ItemPrices;
import it.plannershop.common.ListQuery;
import it.plannershop.common.PageResponse;
import it.plannershop.customer.Customer;
import it.plannershop.customer.CustomerRepository;
import it.plannershop.product.Product;
import it.plannershop.product.ProductRepository;
import it.plannershop.sale.SaleDtos.SaleDto;
import it.plannershop.sale.SaleDtos.SaleLineRequest;
import it.plannershop.sale.SaleDtos.SaleRequest;
import it.plannershop.security.CurrentUser;
import it.plannershop.serviceitem.ServiceItem;
import it.plannershop.serviceitem.ServiceItemRepository;
import it.plannershop.tenant.TenantClock;

/**
 * Sales of the current tenant: registration with stock decrease, cancellation
 * with stock restore, both in a single transaction. See SPECIFICA §7.2.
 */
@Service
public class SaleService {

    private static final Map<String, List<String>> SORTS = Map.of(
            "soldAt", List.of("soldAt"),
            "total", List.of("total"),
            "customerName", List.of("customerName"));

    private static final List<Sort.Order> DEFAULT_ORDER = List.of(Sort.Order.desc("soldAt"), Sort.Order.desc("id"));

    /** Limits used when the list has no date filter (PostgreSQL does not accept Instant.MIN/MAX). */
    private static final Instant NO_START = Instant.parse("1970-01-01T00:00:00Z");
    private static final Instant NO_END = Instant.parse("9999-12-31T00:00:00Z");

    private final SaleRepository sales;
    private final CustomerRepository customers;
    private final ProductRepository products;
    private final ServiceItemRepository services;
    private final TenantClock clock;

    SaleService(SaleRepository sales, CustomerRepository customers, ProductRepository products,
            ServiceItemRepository services, TenantClock clock) {
        this.sales = sales;
        this.customers = customers;
        this.products = products;
        this.services = services;
        this.clock = clock;
    }

    /**
     * Sales, most recent first, with optional filters.
     *
     * @param q          text in the customer's name
     * @param customerId only the sales of this customer
     * @param from       first day (in the tenant's time zone), inclusive
     * @param to         last day, inclusive
     */
    @Transactional(readOnly = true)
    public PageResponse<SaleDto> list(String q, Long customerId, LocalDate from, LocalDate to, Pageable request) {
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.badRequest("error.dateRange");
        }
        ZoneId zone = clock.zone();
        Instant start = from != null ? from.atStartOfDay(zone).toInstant() : NO_START;
        Instant end = to != null ? to.plusDays(1).atStartOfDay(zone).toInstant() : NO_END;
        Pageable pageable = ListQuery.pageable(request, SORTS, Set.of("customerName"), DEFAULT_ORDER);
        return PageResponse.of(sales.search(ListQuery.likePattern(q), customerId != null ? customerId : 0, start, end,
                pageable), SaleDto::of);
    }

    @Transactional(readOnly = true)
    public SaleDto get(Long id) {
        return SaleDto.of(find(id));
    }

    /** Registers a sale now. */
    @Transactional
    public SaleDto create(SaleRequest req) {
        return create(req, Instant.now());
    }

    /**
     * Registers a sale at the given moment (used by the demo data for past sales).
     * The same product or service on more lines is merged into one line, adding
     * quantities and amounts. If a product has not enough stock: 409, nothing changes.
     */
    @Transactional
    public SaleDto create(SaleRequest req, Instant soldAt) {
        Customer customer = customers.findById(req.customerId())
                .orElseThrow(() -> ApiException.notFound("error.notFound.customer"));
        Map<Long, Product> productById = load(req, SaleLineKind.PRODUCT, products::findAllById, Product::getId,
                "error.notFound.product");
        Map<Long, ServiceItem> serviceById = load(req, SaleLineKind.SERVICE, services::findAllById,
                ServiceItem::getId, "error.notFound.service");

        // Lines merged by item, in the order they were first added.
        Map<String, Merged> merged = new LinkedHashMap<>();
        for (SaleLineRequest l : req.lines()) {
            Item item = l.kind() == SaleLineKind.PRODUCT
                    ? Item.of(productById.get(l.itemId()))
                    : Item.of(serviceById.get(l.itemId()));
            BigDecimal paid = SaleAmounts.amountPaid(item.prices().getSalePrice(), l.quantity(), l.discountPercent(),
                    l.customPrice());
            merged.computeIfAbsent(l.kind() + "-" + l.itemId(), k -> new Merged(l.kind(), l.itemId(), item))
                    .add(l.quantity(), paid);
        }

        Long tenantId = CurrentUser.tenantId().orElseThrow();
        Sale sale = new Sale(customer.getId(), customer.getFirstName() + " " + customer.getLastName(), soldAt,
                CurrentUser.id());
        for (Merged m : merged.values()) {
            if (m.kind == SaleLineKind.PRODUCT && products.takeFromStock(m.itemId, tenantId, m.quantity) == 0) {
                Product p = productById.get(m.itemId);
                throw ApiException.conflict("sale.insufficientStock", m.item.description(), p.getQuantity());
            }
            BigDecimal list = SaleAmounts.listAmount(m.item.prices().getSalePrice(), m.quantity);
            sale.addLine(new SaleLine(m.kind, m.itemId, m.item.description(), m.item.prices().copy(), m.quantity,
                    m.paid, SaleAmounts.discountPercent(list, m.paid)));
        }
        return SaleDto.of(sales.saveAndFlush(sale));
    }

    /**
     * Cancels the sale (soft delete) and puts the products back in stock, also
     * those deleted meanwhile. A sale already cancelled is not found (404).
     */
    @Transactional
    public void cancel(Long id) {
        Sale sale = find(id);
        Long tenantId = CurrentUser.tenantId().orElseThrow();
        for (SaleLine l : sale.getLines()) {
            if (l.getKind() == SaleLineKind.PRODUCT) {
                products.putBackInStock(l.getItemId(), tenantId, l.getQuantity());
            }
        }
        sale.delete(CurrentUser.id());
    }

    private Sale find(Long id) {
        return sales.findById(id).orElseThrow(() -> ApiException.notFound("error.notFound.sale"));
    }

    /** The products (or services) of the request, by id; 404 if one does not exist or is deleted. */
    private static <T> Map<Long, T> load(SaleRequest req, SaleLineKind kind, Function<Set<Long>, List<T>> finder,
            Function<T, Long> id, String notFoundKey) {
        Set<Long> ids = req.lines().stream().filter(l -> l.kind() == kind).map(SaleLineRequest::itemId)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, T> found = finder.apply(ids).stream().collect(Collectors.toMap(id, Function.identity()));
        if (found.size() != ids.size()) {
            throw ApiException.notFound(notFoundKey);
        }
        return found;
    }

    /** What the line copies from the catalog. */
    private record Item(String description, ItemPrices prices) {

        static Item of(Product p) {
            return new Item(p.getBrand() + " " + p.getDescription(), p.getPrices());
        }

        static Item of(ServiceItem s) {
            return new Item(s.getName(), s.getPrices());
        }
    }

    /** Lines of the request for the same item, added together. */
    private static final class Merged {
        final SaleLineKind kind;
        final Long itemId;
        final Item item;
        int quantity;
        BigDecimal paid = BigDecimal.ZERO.setScale(2);

        Merged(SaleLineKind kind, Long itemId, Item item) {
            this.kind = kind;
            this.itemId = itemId;
            this.item = item;
        }

        void add(int qty, BigDecimal amount) {
            quantity += qty;
            paid = paid.add(amount);
        }
    }
}
