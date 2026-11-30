package dev.balaio.catalog.seller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Seller profiles: the public one shown on a storefront, and the signed-in seller's own. */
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

    /** The seller the API key belongs to; the dashboard uses it to check a key at sign-in. */
    @GetMapping("/seller/me")
    SellerService.SellerView me(@RequestAttribute(CurrentSeller.ATTRIBUTE) Seller seller) {
        return sellers.view(seller.slug());
    }
}
