package it.plannershop.sale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

import it.plannershop.AbstractTenantTest;

class SaleTests extends AbstractTenantTest {

    private static final String URL = "/api/sales";

    private long customer;
    private long cream;
    private long facial;

    @BeforeEach
    void catalog() throws Exception {
        customer = id(create("/api/customers", admin, """
                {"firstName":"Giulia","lastName":"Rossi"}"""));
        cream = product("DERMALUXE", "Crema 50ml", 5, "25.00");
        facial = id(create("/api/services", admin, """
                {"name":"Pulizia viso","description":"Trattamento","vatRate":22,"priceBase":"NET",
                 "netPrice":30,"salePrice":45}"""));
    }

    private long product(String brand, String description, int quantity, String salePrice) throws Exception {
        return id(create("/api/products", admin, """
                {"brand":"%s","description":"%s","quantity":%d,"vatRate":22,"priceBase":"NET",
                 "netPrice":10,"salePrice":%s}""".formatted(brand, description, quantity, salePrice)));
    }

    private int stock(long productId) throws Exception {
        return JsonPath.read(call(get("/api/products/" + productId), admin).andReturn().getResponse()
                .getContentAsString(), "$.quantity");
    }

    private String sale(String lines) {
        return """
                {"customerId":%d,"lines":[%s]}""".formatted(customer, lines);
    }

    private String productLine(long id, int qty, String extra) {
        return """
                {"kind":"PRODUCT","itemId":%d,"quantity":%d%s}""".formatted(id, qty, extra);
    }

    private String serviceLine(long id, String extra) {
        return """
                {"kind":"SERVICE","itemId":%d,"quantity":1%s}""".formatted(id, extra);
    }

    @Test
    void registerASaleTakesTheProductsOutOfStock() throws Exception {
        String json = send(post(URL), operator, sale(
                productLine(cream, 2, ",\"discountPercent\":10") + "," + serviceLine(facial, ",\"customPrice\":40")))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.customerName").value("Giulia Rossi"))
                .andExpect(jsonPath("$.total").value(85.00))
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[0].kind").value("PRODUCT"))
                .andExpect(jsonPath("$.lines[0].description").value("DERMALUXE Crema 50ml"))
                .andExpect(jsonPath("$.lines[0].quantity").value(2))
                .andExpect(jsonPath("$.lines[0].salePrice").value(25.00))
                .andExpect(jsonPath("$.lines[0].amountPaid").value(45.00))
                .andExpect(jsonPath("$.lines[0].discountPercent").value(10.00))
                .andExpect(jsonPath("$.lines[1].description").value("Pulizia viso"))
                .andExpect(jsonPath("$.lines[1].amountPaid").value(40.00))
                .andExpect(jsonPath("$.lines[1].discountPercent").value(11.11))
                .andReturn().getResponse().getContentAsString();
        assertThat(stock(cream)).isEqualTo(3);
        call(get(URL + "/" + id(json)), operator).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(85.00));
    }

    @Test
    void theSameItemTwiceBecomesOneLine() throws Exception {
        send(post(URL), admin, sale(productLine(cream, 1, "") + "," + productLine(cream, 2, ",\"discountPercent\":50")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines", hasSize(1)))
                .andExpect(jsonPath("$.lines[0].quantity").value(3))
                // 25 + 25 (50% of 50) = 50 out of 75
                .andExpect(jsonPath("$.lines[0].amountPaid").value(50.00))
                .andExpect(jsonPath("$.lines[0].discountPercent").value(33.33));
        assertThat(stock(cream)).isEqualTo(2);
    }

    @Test
    void notEnoughStockChangesNothing() throws Exception {
        long other = product("SKINLAB", "Maschera", 10, "9.90");
        send(post(URL).header("Accept-Language", "it"), admin,
                sale(productLine(other, 1, "") + "," + productLine(cream, 6, "")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Giacenza insufficiente per DERMALUXE Crema 50ml: disponibili 5"));
        // the first product was not taken out of stock either
        assertThat(stock(other)).isEqualTo(10);
        assertThat(stock(cream)).isEqualTo(5);
        call(get(URL), admin).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void cancelPutsTheProductsBackInStockAlsoWhenDeleted() throws Exception {
        long id = id(create(URL, operator, sale(productLine(cream, 4, "") + "," + serviceLine(facial, ""))));
        assertThat(stock(cream)).isEqualTo(1);
        call(delete("/api/products/" + cream), admin).andExpect(status().isNoContent());

        call(post(URL + "/" + id + "/cancel"), operator).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT quantity FROM product WHERE id = ?", Integer.class, cream)).isEqualTo(5);
        call(get(URL + "/" + id), admin).andExpect(status().isNotFound());
        call(get(URL), admin).andExpect(jsonPath("$.total").value(0));
        // not twice
        call(post(URL + "/" + id + "/cancel"), admin).andExpect(status().isNotFound());
    }

    @Test
    void theSaleKeepsPricesAndNamesOfThatMoment() throws Exception {
        long id = id(create(URL, admin, sale(serviceLine(facial, ""))));
        send(put("/api/services/" + facial), admin, """
                {"name":"Pulizia viso deluxe","description":"Trattamento","vatRate":22,"priceBase":"NET",
                 "netPrice":40,"salePrice":60,"version":0}""").andExpect(status().isOk());
        call(delete("/api/customers/" + customer), admin).andExpect(status().isNoContent());

        call(get(URL + "/" + id), admin)
                .andExpect(jsonPath("$.customerName").value("Giulia Rossi"))
                .andExpect(jsonPath("$.lines[0].description").value("Pulizia viso"))
                .andExpect(jsonPath("$.lines[0].salePrice").value(45.00))
                .andExpect(jsonPath("$.total").value(45.00));
        // a deleted customer cannot buy any more
        send(post(URL), admin, sale(serviceLine(facial, ""))).andExpect(status().isNotFound());
    }

    @Test
    void deletedOrMissingItemsCannotBeSold() throws Exception {
        call(delete("/api/products/" + cream), admin).andExpect(status().isNoContent());
        send(post(URL), admin, sale(productLine(cream, 1, ""))).andExpect(status().isNotFound());
        send(post(URL), admin, sale(serviceLine(999_999, ""))).andExpect(status().isNotFound());
        long empty = product("X", "Esaurito", 0, "1");
        send(post(URL), admin, sale(productLine(empty, 1, ""))).andExpect(status().isConflict());
    }

    @Test
    void validation() throws Exception {
        send(post(URL), admin, sale("")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.lines").exists());
        send(post(URL), admin, sale(productLine(cream, 0, ",\"discountPercent\":10,\"customPrice\":5")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['lines[0].quantity']").exists())
                .andExpect(jsonPath("$.errors['lines[0].customPrice']").exists());
        send(post(URL), admin, sale(serviceLine(facial, ",\"discountPercent\":101")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['lines[0].discountPercent']").exists());
        send(post(URL), admin, """
                {"lines":[%s]}""".formatted(serviceLine(facial, ""))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.customerId").exists());
    }

    @Test
    void listWithFilters() throws Exception {
        long other = id(create("/api/customers", admin, """
                {"firstName":"Marco","lastName":"Bianchi"}"""));
        create(URL, admin, sale(serviceLine(facial, "")));
        create(URL, admin, """
                {"customerId":%d,"lines":[%s]}""".formatted(other, productLine(cream, 1, "")));

        call(get(URL), operator).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].customerName").value("Marco Bianchi"));
        call(get(URL + "?customerId=" + customer), admin).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].customerName").value("Giulia Rossi"));
        call(get(URL + "?q=bianc"), admin).andExpect(jsonPath("$.total").value(1));
        call(get(URL + "?sort=total,desc"), admin).andExpect(jsonPath("$.items[0].total").value(45.00));

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Rome"));
        call(get(URL + "?from=" + today + "&to=" + today), admin).andExpect(jsonPath("$.total").value(2));
        call(get(URL + "?to=" + today.minusDays(1)), admin).andExpect(jsonPath("$.total").value(0));
        call(get(URL + "?from=" + today + "&to=" + today.minusDays(1)), admin).andExpect(status().isBadRequest());

        // other businesses see nothing and cannot cancel
        call(get(URL), otherTenantAdmin).andExpect(jsonPath("$.total").value(0));
        long id = ((Number) JsonPath.read(call(get(URL), admin).andReturn().getResponse().getContentAsString(),
                "$.items[0].id")).longValue();
        call(post(URL + "/" + id + "/cancel"), otherTenantAdmin).andExpect(status().isNotFound());
        call(get(URL + "/" + id), otherTenantAdmin).andExpect(status().isNotFound());
    }
}
