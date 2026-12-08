package it.plannershop.sale;

import java.net.URI;
import java.time.LocalDate;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import it.plannershop.common.PageResponse;
import it.plannershop.sale.SaleDtos.SaleDto;
import it.plannershop.sale.SaleDtos.SaleRequest;
import jakarta.validation.Valid;

/** Sales: ADMIN and OPERATOR register and cancel them (SPECIFICA §5.3). */
@RestController
@RequestMapping("/api/sales")
@PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR')")
public class SaleController {

    private final SaleService service;

    SaleController(SaleService service) {
        this.service = service;
    }

    /** {@code GET /api/sales?q=rossi&customerId=5&from=2026-01-01&to=2026-01-31&sort=total,desc} */
    @GetMapping
    PageResponse<SaleDto> list(@RequestParam(required = false) String q,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        return service.list(q, customerId, from, to, pageable);
    }

    @GetMapping("/{id}")
    SaleDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    ResponseEntity<SaleDto> create(@Valid @RequestBody SaleRequest body) {
        SaleDto created = service.create(body);
        return ResponseEntity.created(URI.create("/api/sales/" + created.id())).body(created);
    }

    /** Cancels the sale and restores the stock of its products. */
    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable Long id) {
        service.cancel(id);
    }
}
