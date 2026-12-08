package dev.balaio.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * The catalog's {@code GET /products/{id}}, {@code GET /seller/me} and the seller's own
 * {@code GET /seller/products[/{id}]}, served from memory.
 */
public final class FakeCatalog {

    /** @param status ACTIVE, DRAFT or ARCHIVED; only ACTIVE products are found on the public API */
    public record Product(UUID id, String sku, String title, long priceMinor, UUID sellerId, String sellerName,
            String categorySlug, String status) {}

    public record Seller(UUID id, String slug, String name) {}

    private final Map<UUID, Product> products = new ConcurrentHashMap<>();
    private final ObjectMapper json = new ObjectMapper();
    private final HttpServer server;
    private final Map<String, Seller> sellersByKey = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger sellerLookups = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean down;
    private volatile int sellerMeStatus;

    public FakeCatalog() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/products/", this::handle);
        server.createContext("/seller/me", this::handleSellerMe);
        server.createContext("/seller/products", this::handleSellerProducts);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public Product add(String title, long priceMinor) {
        return add(title, priceMinor, UUID.fromString("00000000-0000-4000-b000-000000000001"), "Casa Aroma (sample)");
    }

    public Product add(String title, long priceMinor, UUID sellerId, String sellerName) {
        return add(title, priceMinor, sellerId, sellerName, "cozinha");
    }

    /** {@code categorySlug} is one of the catalog's category slugs, such as {@code cafe} or {@code moda}. */
    public Product add(String title, long priceMinor, UUID sellerId, String sellerName, String categorySlug) {
        var product = new Product(UUID.randomUUID(), "SKU-" + UUID.randomUUID().toString().substring(0, 8), title,
                priceMinor, sellerId, sellerName, categorySlug, "ACTIVE");
        products.put(product.id(), product);
        return product;
    }

    /** A product of {@code seller} in {@code status}, as its seller API lists it. */
    public Product addFor(Seller seller, String title, String status) {
        var product = new Product(UUID.randomUUID(), "SKU-" + UUID.randomUUID().toString().substring(0, 8), title, 1990,
                seller.id(), seller.name(), "cozinha", status);
        products.put(product.id(), product);
        return product;
    }

    public void remove(UUID id) {
        products.remove(id);
    }

    public void down(boolean down) {
        this.down = down;
    }

    /** A seller whose API key is {@code apiKey}, as {@code GET /seller/me} sees it. */
    public Seller addSeller(String apiKey, String name) {
        var seller = new Seller(UUID.randomUUID(), "seller-" + UUID.randomUUID().toString().substring(0, 8), name);
        sellersByKey.put(apiKey, seller);
        return seller;
    }

    /** How many times {@code GET /seller/me} was called. */
    public int sellerLookups() {
        return sellerLookups.get();
    }

    /** Makes {@code GET /seller/me} answer {@code status} (0 restores normal answers). */
    public void sellerMeFails(int status) {
        this.sellerMeStatus = status;
    }

    public void reset() {
        down = false;
        sellerMeStatus = 0;
    }

    private void handleSellerMe(HttpExchange exchange) throws IOException {
        try (exchange) {
            sellerLookups.incrementAndGet();
            if (down) {
                send(exchange, 503, "{\"title\":\"Service Unavailable\",\"status\":503}");
                return;
            }
            if (sellerMeStatus != 0) {
                send(exchange, sellerMeStatus, "{\"status\":" + sellerMeStatus + "}");
                return;
            }
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            Seller seller = header != null && header.startsWith("Bearer ") ? sellersByKey.get(header.substring(7)) : null;
            if (seller == null) {
                send(exchange, 401, "{\"type\":\"https://balaio.dev/problems/unauthenticated\",\"status\":401}");
                return;
            }
            send(exchange, 200, json.writeValueAsString(Map.of("id", seller.id(), "slug", seller.slug(), "name",
                    seller.name(), "activeProducts", 0)));
        }
    }

    /** The key's seller's products, any status, oldest first; another seller's product is 404. */
    private void handleSellerProducts(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (down) {
                send(exchange, 503, "{\"title\":\"Service Unavailable\",\"status\":503}");
                return;
            }
            String header = exchange.getRequestHeaders().getFirst("Authorization");
            Seller seller = header != null && header.startsWith("Bearer ") ? sellersByKey.get(header.substring(7)) : null;
            if (seller == null) {
                send(exchange, 401, "{\"type\":\"https://balaio.dev/problems/unauthenticated\",\"status\":401}");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            var own = products.values().stream().filter(p -> p.sellerId().equals(seller.id())).toList();
            if (path.equals("/seller/products")) {
                var query = parseQuery(exchange.getRequestURI().getRawQuery());
                int page = Integer.parseInt(query.getOrDefault("page", "1"));
                int size = Integer.parseInt(query.getOrDefault("size", "20"));
                var items = own.stream().sorted(java.util.Comparator.comparing(Product::title).thenComparing(Product::id))
                        .skip((long) (page - 1) * size).limit(size).map(FakeCatalog::sellerView).toList();
                send(exchange, 200, json.writeValueAsString(Map.of("items", items, "page", page, "size", size)));
                return;
            }
            String id = path.substring("/seller/products/".length());
            var product = own.stream().filter(p -> p.id().toString().equals(id)).findFirst();
            if (product.isEmpty()) {
                send(exchange, 404, "{\"type\":\"https://balaio.dev/problems/not-found\",\"status\":404}");
                return;
            }
            send(exchange, 200, json.writeValueAsString(sellerView(product.get())));
        }
    }

    private static Map<String, Object> sellerView(Product product) {
        return Map.of("id", product.id(), "sellerId", product.sellerId(), "sku", product.sku(), "title", product.title(),
                "categorySlug", product.categorySlug(), "priceMinor", product.priceMinor(), "currency", "BRL",
                "status", product.status(), "version", 0);
    }

    private static Map<String, String> parseQuery(String query) {
        var result = new java.util.HashMap<String, String>();
        if (query != null) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                result.put(kv[0], kv.length > 1 ? kv[1] : "");
            }
        }
        return result;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (down) {
                send(exchange, 503, "{\"title\":\"Service Unavailable\",\"status\":503}");
                return;
            }
            String id = exchange.getRequestURI().getPath().substring("/products/".length());
            Product product;
            try {
                product = products.get(UUID.fromString(id));
            } catch (IllegalArgumentException e) {
                product = null;
            }
            if (product == null || !"ACTIVE".equals(product.status())) {
                send(exchange, 404, "{\"type\":\"https://balaio.dev/problems/not-found\",\"status\":404}");
                return;
            }
            var body = Map.of(
                    "id", product.id(),
                    "sku", product.sku(),
                    "title", product.title(),
                    "description", "",
                    "category", Map.of("slug", product.categorySlug(), "name", product.categorySlug()),
                    "priceMinor", product.priceMinor(),
                    "currency", "BRL",
                    "seller", Map.of("id", product.sellerId(), "slug", "casa-aroma", "name", product.sellerName()),
                    "updatedAt", "2026-11-29T10:00:00Z");
            send(exchange, 200, json.writeValueAsString(body));
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", status == 200 ? "application/json" : "application/problem+json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
