package dev.balaio.catalog.product;

import dev.balaio.catalog.error.CatalogException;
import dev.balaio.catalog.search.SearchOutbox;
import dev.balaio.catalog.seller.Seller;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Seller-side product writes. Each write marks the product for re-indexing in the same transaction. */
@Service
public class ProductService {

    static final int MAX_PAGE_SIZE = 100;

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final SearchOutbox outbox;

    private final ProductImageRepository images;
    public ProductService(ProductRepository products, CategoryRepository categories, SearchOutbox outbox,
                          ProductImageRepository images) {
        this.products = products;
        this.images = images;
        this.categories = categories;
        this.outbox = outbox;
    }

    @Transactional
    public Product create(Seller seller, ProductRequest request) {
        if (request.sku() == null) {
            throw CatalogException.validation("sku must not be null");
        }
        checkReferences(request);
        ProductStatus status = request.status() == null ? ProductStatus.DRAFT : request.status();
        Product product = products.insert(seller.id(), request, status)
                .orElseThrow(() -> CatalogException.duplicateSku(request.sku(),
                        products.findIdBySku(seller.id(), request.sku()).orElseThrow()));
        outbox.enqueue(product.id());
        return product;
    }

    @Transactional
    public Product update(Seller seller, UUID id, long expectedVersion, ProductRequest request) {
        Product current = getOwn(seller, id);
        if (request.sku() != null && !request.sku().equals(current.sku())) {
            throw CatalogException.validation("sku cannot change; create a new product instead");
        }
        checkReferences(request);
        ProductStatus status = request.status() == null ? current.status() : request.status();
        Product updated = products.update(seller.id(), id, expectedVersion, request, status)
                .orElseThrow(() -> CatalogException.versionMismatch(getOwn(seller, id).version()));
        outbox.enqueue(id);
        return updated;
    }

    public Product getOwn(Seller seller, UUID id) {
        return products.findOwn(seller.id(), id).orElseThrow(() -> notFound(id));
    }

    public List<Product> listOwn(Seller seller, ProductStatus status, int page, int size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw CatalogException.validation("page must be at least 1 and size between 1 and " + MAX_PAGE_SIZE);
        }
        return products.listOwn(seller.id(), status, size, (page - 1) * size);
    }

    public SellerProductController.Summary summaryOwn(Seller seller) {
        return products.countsByStatus(seller.id());
    }

    public PublicProduct getPublic(UUID id) {
        return products.findPublic(id).map(product -> product.withImages(images.imagesOf(id))).orElseThrow(() -> notFound(id));
    }

    private void checkReferences(ProductRequest request) {
        if (!"BRL".equals(request.currency())) {
            throw CatalogException.unsupportedCurrency(request.currency());
        }
        if (categories.find(request.categorySlug()).isEmpty()) {
            throw CatalogException.unknownCategory(request.categorySlug());
        }
    }

    private static CatalogException notFound(UUID id) {
        return CatalogException.notFound("product " + id + " does not exist");
    }
}
