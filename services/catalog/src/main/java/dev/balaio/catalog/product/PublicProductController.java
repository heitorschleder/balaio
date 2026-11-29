package dev.balaio.catalog.product;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Product page data, read from Postgres (always current, unlike search). */
@RestController
public class PublicProductController {

    private final ProductService products;

    public PublicProductController(ProductService products) {
        this.products = products;
    }

    @GetMapping("/products/{id}")
    PublicProduct get(@PathVariable UUID id) {
        return products.getPublic(id);
    }
}
