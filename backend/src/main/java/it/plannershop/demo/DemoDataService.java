package it.plannershop.demo;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.plannershop.common.ApiException;
import it.plannershop.common.AppProperties;
import it.plannershop.customer.CustomerDtos.CustomerDto;
import it.plannershop.customer.CustomerRepository;
import it.plannershop.customer.CustomerService;
import it.plannershop.product.ProductDtos.ProductDto;
import it.plannershop.product.ProductRepository;
import it.plannershop.product.ProductService;
import it.plannershop.sale.SaleService;
import it.plannershop.security.CurrentUser;
import it.plannershop.serviceitem.ServiceItemDtos.ServiceItemDto;
import it.plannershop.serviceitem.ServiceItemRepository;
import it.plannershop.serviceitem.ServiceItemService;
import it.plannershop.supplier.SupplierRepository;
import it.plannershop.supplier.SupplierService;
import it.plannershop.tenant.Tenant;
import it.plannershop.tenant.TenantRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Demo data (customers, suppliers, products, services) for a newly installed
 * business, read from {@code demo/demo-data.json}. They can be loaded only
 * while the business has none of these records, so real data is never mixed
 * with demo data. All the people and companies in the file are fictional.
 *
 * <p>With {@code app.demo-reset} the ADMIN can also wipe the data of the
 * business and load the demo data again (development and demo installations).
 */
@Service
public class DemoDataService {

    private static final String RESOURCE = "demo/demo-data.json";

    /**
     * Tables emptied by the reset, children first. Every new table with data of
     * the business (sales, appointments, ...) must be added here.
     */
    private static final List<String> RESET_TABLES = List.of(
            "sale_line", "sale", "customer", "supplier", "product", "service_item");

    private final AppProperties app;
    private final JsonMapper json;
    private final Validator validator;
    private final CustomerRepository customerRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final ServiceItemRepository serviceRepository;
    private final CustomerService customers;
    private final SupplierService suppliers;
    private final ProductService products;
    private final ServiceItemService services;
    private final SaleService sales;
    private final TenantRepository tenants;
    private final JdbcTemplate jdbc;

    DemoDataService(AppProperties app, JsonMapper json, Validator validator, TenantRepository tenants, JdbcTemplate jdbc,
            CustomerRepository customerRepository, SupplierRepository supplierRepository,
            ProductRepository productRepository, ServiceItemRepository serviceRepository,
            CustomerService customers, SupplierService suppliers, ProductService products,
            ServiceItemService services, SaleService sales) {
        this.app = app;
        this.json = json;
        this.validator = validator;
        this.tenants = tenants;
        this.jdbc = jdbc;
        this.customerRepository = customerRepository;
        this.supplierRepository = supplierRepository;
        this.productRepository = productRepository;
        this.serviceRepository = serviceRepository;
        this.customers = customers;
        this.suppliers = suppliers;
        this.products = products;
        this.services = services;
        this.sales = sales;
    }

    /** Numbers of records created by the import. */
    public record ImportResult(int customers, int suppliers, int products, int services, int sales) {
    }

    /**
     * @param available the business is empty: the demo data can be loaded
     * @param resettable the business can be reset to the demo data
     */
    public record Status(boolean available, boolean resettable) {
    }

    @Transactional(readOnly = true)
    public Status status() {
        return new Status(app.demoData() && isEmpty(), app.demoReset());
    }

    /** Creates the demo data in the current business, all or nothing. */
    @Transactional
    public ImportResult load() {
        if (!app.demoData()) {
            throw ApiException.forbidden("demoData.disabled");
        }
        if (!isEmpty()) {
            throw ApiException.conflict("demoData.notEmpty");
        }
        return loadData();
    }

    /**
     * Permanently deletes sales, customers, suppliers, products and services of
     * the current business (also the soft-deleted ones) and loads the demo data,
     * all or nothing. Users and settings are not touched.
     *
     * @param confirmName name of the business typed by the user, as confirmation
     */
    @Transactional
    public ImportResult reset(String confirmName) {
        if (!app.demoReset()) {
            throw ApiException.forbidden("demoData.resetDisabled");
        }
        Long tenantId = CurrentUser.tenantId().orElseThrow();
        Tenant tenant = tenants.findById(tenantId).orElseThrow();
        if (confirmName == null || !confirmName.strip().equalsIgnoreCase(tenant.getName().strip())) {
            throw ApiException.badRequest("demoData.wrongName");
        }
        for (String table : RESET_TABLES) {
            jdbc.update("DELETE FROM " + table + " WHERE tenant_id = ?", tenantId);
        }
        return loadData();
    }

    private ImportResult loadData() {
        DemoData data = read();
        List<CustomerDto> c = create(data.customers(), customers::create);
        create(data.suppliers(), suppliers::create);
        List<ProductDto> p = create(data.products(), products::create);
        List<ServiceItemDto> s = create(data.services(), services::create);
        // Past sales, so that lists and statistics have something to show.
        var requests = DemoSales.generate(c, p, s, Instant.now());
        requests.forEach(r -> sales.create(r.request(), r.soldAt()));
        return new ImportResult(c.size(), data.suppliers().size(), p.size(), s.size(), requests.size());
    }

    private boolean isEmpty() {
        return customerRepository.count() == 0 && supplierRepository.count() == 0
                && productRepository.count() == 0 && serviceRepository.count() == 0;
    }

    private DemoData read() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            return json.readValue(in, DemoData.class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + RESOURCE, e);
        }
    }

    /** Validates every request like the controllers do: an invalid file is a bug, not a user error. */
    private <T, R> List<R> create(List<T> requests, Function<T, R> creator) {
        List<R> created = new ArrayList<>();
        for (T request : requests) {
            Set<ConstraintViolation<T>> violations = validator.validate(request);
            if (!violations.isEmpty()) {
                throw new IllegalStateException("Invalid demo data " + request + ": " + violations);
            }
            created.add(creator.apply(request));
        }
        return created;
    }
}
