package dev.balaio.catalog.product;

import dev.balaio.catalog.error.CatalogException;
import dev.balaio.catalog.seller.CurrentSeller;
import dev.balaio.catalog.seller.Seller;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The seller API: a seller sees and edits only its own products. */
@RestController
@RequestMapping("/seller/products")
public class SellerProductController {

    public record ProductPage(List<Product> items, int page, int size) {}

    /** How many of the seller's products are in each status. */
    public record Summary(long active, long draft, long archived) {}

    private final ProductService products;

    public SellerProductController(ProductService products) {
        this.products = products;
    }

    @PostMapping
    ResponseEntity<Product> create(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller,
                                   @Valid @RequestBody ProductRequest request) {
        Product product = products.create(seller, request);
        return ResponseEntity.created(URI.create("/seller/products/" + product.id()))
                .eTag(etag(product))
                .body(product);
    }

    @GetMapping
    ProductPage list(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller,
                     @RequestParam(required = false) ProductStatus status,
                     @RequestParam(defaultValue = "1") int page,
                     @RequestParam(defaultValue = "20") int size) {
        return new ProductPage(products.listOwn(seller, status, page, size), page, size);
    }

    @GetMapping("/summary")
    Summary summary(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller) {
        return products.summaryOwn(seller);
    }

    @GetMapping("/{id}")
    ResponseEntity<Product> get(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller, @PathVariable UUID id) {
        Product product = products.getOwn(seller, id);
        return ResponseEntity.ok().eTag(etag(product)).body(product);
    }

    @PutMapping("/{id}")
    ResponseEntity<Product> update(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller,
                                   @PathVariable UUID id,
                                   @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                   @Valid @RequestBody ProductRequest request) {
        Product product = products.update(seller, id, expectedVersion(seller, id, ifMatch), request);
        return ResponseEntity.ok().eTag(etag(product)).body(product);
    }

    private static String etag(Product product) {
        return "\"" + product.version() + "\"";
    }

    /** {@code If-Match: "<version>"}; anything that is not one of our ETags can never match. */
    private long expectedVersion(Seller seller, UUID id, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw CatalogException.preconditionRequired();
        }
        String value = ifMatch.trim();
        if (value.length() > 2 && value.startsWith("\"") && value.endsWith("\"")) {
            try {
                return Long.parseLong(value.substring(1, value.length() - 1));
            } catch (NumberFormatException ignored) {
                // falls through: an ETag we never issued
            }
        }
        throw CatalogException.versionMismatch(products.getOwn(seller, id).version());
    }
}
