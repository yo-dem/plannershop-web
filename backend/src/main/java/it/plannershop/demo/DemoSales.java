package it.plannershop.demo;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import it.plannershop.customer.CustomerDtos.CustomerDto;
import it.plannershop.product.ProductDtos.ProductDto;
import it.plannershop.sale.SaleDtos.SaleLineRequest;
import it.plannershop.sale.SaleDtos.SaleRequest;
import it.plannershop.sale.SaleLineKind;
import it.plannershop.serviceitem.ServiceItemDtos.ServiceItemDto;

/**
 * Past sales of the demo data: always the same ones (fixed random seed), spread
 * over the last months, oldest first. They only use products still in stock
 * and leave at least a few pieces of each one.
 */
final class DemoSales {

    static final int COUNT = 40;
    private static final int DAYS = 120;
    private static final BigDecimal[] DISCOUNTS = { new BigDecimal("10"), new BigDecimal("15"), new BigDecimal("20") };

    record DemoSale(SaleRequest request, Instant soldAt) {
    }

    private DemoSales() {
    }

    static List<DemoSale> generate(List<CustomerDto> customers, List<ProductDto> products,
            List<ServiceItemDto> services, Instant now) {
        Random random = new Random(20261208L);
        Map<Long, Integer> stock = new HashMap<>();
        products.forEach(p -> stock.put(p.id(), p.quantity()));
        List<DemoSale> result = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            CustomerDto customer = customers.get(random.nextInt(customers.size()));
            List<SaleLineRequest> lines = new ArrayList<>();
            lines.add(line(SaleLineKind.SERVICE, services.get(random.nextInt(services.size())).id(), 1, random));
            if (random.nextInt(3) == 0) {
                lines.add(line(SaleLineKind.SERVICE, services.get(random.nextInt(services.size())).id(), 1, random));
            }
            if (random.nextBoolean()) {
                ProductDto p = products.get(random.nextInt(products.size()));
                int qty = 1 + random.nextInt(2);
                if (stock.get(p.id()) - qty >= 3) {
                    stock.merge(p.id(), -qty, Integer::sum);
                    lines.add(line(SaleLineKind.PRODUCT, p.id(), qty, random));
                }
            }
            // Between 1 and DAYS days ago, during opening hours (9-19 UTC is close enough).
            Instant day = now.minus(Duration.ofDays(1 + random.nextInt(DAYS))).truncatedTo(ChronoUnit.DAYS);
            Instant soldAt = day.plus(Duration.ofMinutes(9 * 60 + random.nextInt(10 * 60)));
            result.add(new DemoSale(new SaleRequest(customer.id(), lines), soldAt));
        }
        result.sort(Comparator.comparing(DemoSale::soldAt));
        return result;
    }

    /** One line in five has a discount. */
    private static SaleLineRequest line(SaleLineKind kind, Long id, int qty, Random random) {
        BigDecimal discount = random.nextInt(5) == 0 ? DISCOUNTS[random.nextInt(DISCOUNTS.length)] : null;
        return new SaleLineRequest(kind, id, qty, discount, null);
    }
}
