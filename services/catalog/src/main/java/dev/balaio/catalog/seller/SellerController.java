package dev.balaio.catalog.seller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Public seller profile, as shown on a storefront. */
@RestController
public class SellerController {

    private final SellerService sellers;

    public SellerController(SellerService sellers) {
        this.sellers = sellers;
    }

    @GetMapping("/sellers/{slug}")
    SellerService.SellerView get(@PathVariable String slug) {
        return sellers.view(slug);
    }
}
