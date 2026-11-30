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

/** The catalog's {@code GET /products/{id}}, served from memory. */
public final class FakeCatalog {

    public record Product(UUID id, String sku, String title, long priceMinor, UUID sellerId, String sellerName) {}

    private final Map<UUID, Product> products = new ConcurrentHashMap<>();
    private final ObjectMapper json = new ObjectMapper();
    private final HttpServer server;
    private volatile boolean down;

    public FakeCatalog() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/products/", this::handle);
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
        var product = new Product(UUID.randomUUID(), "SKU-" + UUID.randomUUID().toString().substring(0, 8), title,
                priceMinor, sellerId, sellerName);
        products.put(product.id(), product);
        return product;
    }

    public void remove(UUID id) {
        products.remove(id);
    }

    public void down(boolean down) {
        this.down = down;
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
            if (product == null) {
                send(exchange, 404, "{\"type\":\"https://balaio.dev/problems/not-found\",\"status\":404}");
                return;
            }
            var body = Map.of(
                    "id", product.id(),
                    "sku", product.sku(),
                    "title", product.title(),
                    "description", "",
                    "category", Map.of("slug", "cozinha", "name", "Cozinha"),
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
