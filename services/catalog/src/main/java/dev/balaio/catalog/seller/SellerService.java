package dev.balaio.catalog.seller;

import dev.balaio.catalog.error.CatalogException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SellerService {

    public record CreatedSeller(Seller seller, String apiKey) {}

    public record SellerView(UUID id, String slug, String name, long activeProducts) {}

    private final SellerRepository sellers;

    public SellerService(SellerRepository sellers) {
        this.sellers = sellers;
    }

    @Transactional
    public CreatedSeller create(String slug, String name) {
        var seller = new Seller(UUID.randomUUID(), slug, name, Instant.now().truncatedTo(ChronoUnit.MICROS));
        if (!sellers.insert(seller)) {
            throw CatalogException.sellerExists(slug);
        }
        String key = ApiKeys.generate();
        sellers.insertApiKey(seller.id(), ApiKeys.hash(key), ApiKeys.hint(key));
        return new CreatedSeller(seller, key);
    }

    public SellerView view(String slug) {
        Seller seller = sellers.findBySlug(slug)
                .orElseThrow(() -> CatalogException.notFound("seller " + slug + " does not exist"));
        return new SellerView(seller.id(), seller.slug(), seller.name(), sellers.countActiveProducts(seller.id()));
    }
}
