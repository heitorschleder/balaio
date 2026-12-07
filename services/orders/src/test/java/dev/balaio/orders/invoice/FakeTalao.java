package dev.balaio.orders.invoice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The parts of Talão's API the orders service uses, in memory: issuers (409 on a CNPJ registered twice,
 * lookup by CNPJ), invoices with Talão's idempotency (per issuer and key: same body replays with 200,
 * another body is 409) and their XML. Switches make it fail the way the real one can.
 */
final class FakeTalao {

    private static final Pattern XML_PATH = Pattern.compile("^/invoices/([0-9a-f-]{36})/xml$");
    private static final Pattern INVOICE_PATH = Pattern.compile("^/invoices/([0-9a-f-]{36})$");
    private static final Pattern CANCEL_PATH = Pattern.compile("^/invoices/([0-9a-f-]{36})/cancellation$");

    /** An invoice as stored, with the request that created it. */
    record Invoice(UUID id, UUID issuerId, String key, JsonNode request, ObjectNode view) {}

    private record Refusal(int status, String slug, String detail) {}

    private record Rejection(int code, String reason) {}

    private final ObjectMapper json = new ObjectMapper();
    private final HttpServer server;
    private final Map<String, UUID> issuersByCnpj = new HashMap<>();
    private final Map<UUID, Long> lastNumber = new HashMap<>();
    private final Map<String, Invoice> invoicesByKey = new HashMap<>();
    private final Map<UUID, Invoice> invoices = new HashMap<>();
    private int issuerRegistrations;
    private int creations;
    private boolean down;
    private boolean notTalao;
    private Refusal nextRefusal;
    private Rejection nextRejection;
    private final java.util.Set<UUID> windowClosed = new java.util.HashSet<>();
    private final List<String> cancellations = new java.util.ArrayList<>();

    FakeTalao() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** A valid CNPJ that no other test uses, digits only. */
    static String newCnpj() {
        StringBuilder digits = new StringBuilder(String.format("%08d0001", ThreadLocalRandom.current().nextInt(100_000_000)));
        for (int length = 12; length <= 13; length++) {
            int sum = 0;
            for (int i = 0; i < length; i++) {
                sum += (digits.charAt(i) - '0') * cnpjWeight(length, i);
            }
            int rest = sum % 11;
            digits.append(rest < 2 ? 0 : 11 - rest);
        }
        return digits.toString();
    }

    private static int cnpjWeight(int length, int position) {
        // Weights run 5,4,3,2,9,8,...,2 for the first check digit and 6,5,...,2,9,...,2 for the second.
        int weight = length - position + 1;
        return weight > 9 ? weight - 8 : weight;
    }

    synchronized void down(boolean down) {
        this.down = down;
    }

    /** Every request answers a plain 404 page, as another service at a wrong {@code TALAO_URL} would. */
    synchronized void notTalao(boolean notTalao) {
        this.notTalao = notTalao;
    }

    /** Talão's operator cancelled the invoice: replays of its request now return it as CANCELLED. */
    synchronized void cancel(UUID invoiceId) {
        invoices.get(invoiceId).view().put("status", "CANCELLED");
    }

    /** The next {@code POST /invoices} answers {@code status} with a problem carrying {@code detail}. */
    synchronized void refuseNextWith(int status, String detail) {
        this.nextRefusal = new Refusal(status, status == 409 ? "idempotency-conflict" : "validation", detail);
    }

    /** The next new invoice is numbered but REJECTED by the sandbox authority. */
    synchronized void rejectNextWith(int code, String reason) {
        this.nextRejection = new Rejection(code, reason);
    }

    /** An issuer registered without going through the orders service (Talão kept it, Balaio lost it). */
    synchronized UUID addIssuer(String cnpj) {
        UUID id = UUID.randomUUID();
        issuersByCnpj.put(cnpj, id);
        return id;
    }

    /** Talão's database was recreated: the issuer and its id are gone. */
    synchronized void forgetIssuer(String cnpj) {
        issuersByCnpj.remove(cnpj);
    }

    synchronized UUID issuerId(String cnpj) {
        return issuersByCnpj.get(cnpj);
    }

    synchronized int issuerRegistrations() {
        return issuerRegistrations;
    }

    /** Invoices created (not replayed) with {@code key}, over every issuer. */
    synchronized int creations(String key) {
        return (int) invoicesByKey.values().stream().filter(i -> i.key().equals(key)).count();
    }

    synchronized int creations() {
        return creations;
    }

    synchronized Invoice invoice(UUID id) {
        return invoices.get(id);
    }

    /** More than 24 hours passed since the invoice was authorized: Talão refuses to cancel it. */
    synchronized void closeWindow(UUID invoiceId) {
        windowClosed.add(invoiceId);
    }

    /** {@code POST /invoices/{id}/cancellation} requests received, as {@code "<id>:<reason>"}. */
    synchronized List<String> cancellations() {
        return List.copyOf(cancellations);
    }

    synchronized void reset() {
        down = false;
        notTalao = false;
        nextRefusal = null;
        nextRejection = null;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            synchronized (this) {
                if (down) {
                    send(exchange, 503, "application/problem+json", "{\"title\":\"Service Unavailable\",\"status\":503}");
                    return;
                }
                if (notTalao) {
                    send(exchange, 404, "text/html", "<html><body><h1>404 Not Found</h1></body></html>");
                    return;
                }
                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();
                Matcher xml = XML_PATH.matcher(path);
                Matcher one = INVOICE_PATH.matcher(path);
                Matcher cancel = CANCEL_PATH.matcher(path);
                if (method.equals("POST") && path.equals("/issuers")) {
                    createIssuer(exchange);
                } else if (method.equals("GET") && path.equals("/issuers")) {
                    findIssuer(exchange);
                } else if (method.equals("POST") && path.equals("/invoices")) {
                    issue(exchange);
                } else if (method.equals("POST") && cancel.matches()) {
                    cancelInvoice(exchange, UUID.fromString(cancel.group(1)));
                } else if (method.equals("GET") && one.matches()) {
                    Invoice invoice = invoices.get(UUID.fromString(one.group(1)));
                    if (invoice == null) {
                        problem(exchange, 404, "invoice-not-found", "no invoice " + one.group(1));
                    } else {
                        send(exchange, 200, "application/json", json.writeValueAsString(invoice.view()));
                    }
                } else if (method.equals("GET") && xml.matches()) {
                    Invoice invoice = invoices.get(UUID.fromString(xml.group(1)));
                    if (invoice == null) {
                        problem(exchange, 404, "invoice-not-found", "no invoice " + xml.group(1));
                    } else {
                        send(exchange, 200, "application/xml", "<NFe><infNFe Id=\"NFe"
                                + invoice.view().get("accessKey").asText() + "\"/></NFe>");
                    }
                } else {
                    problem(exchange, 404, "not-found", method + " " + path);
                }
            }
        }
    }

    private void cancelInvoice(HttpExchange exchange, UUID id) throws IOException {
        String reason = json.readTree(exchange.getRequestBody()).path("reason").asText("");
        cancellations.add(id + ":" + reason);
        Invoice invoice = invoices.get(id);
        if (invoice == null) {
            problem(exchange, 404, "invoice-not-found", "no invoice " + id);
        } else if (!"AUTHORIZED".equals(invoice.view().get("status").asText())) {
            problem(exchange, 409, "invoice-not-cancellable", "invoice " + id + " is " + invoice.view().get("status").asText());
        } else if (reason.strip().length() < 15 || reason.strip().length() > 255) {
            problem(exchange, 422, "validation", "reason must be 15 to 255 characters, got " + reason.strip().length());
        } else if (windowClosed.contains(id)) {
            problem(exchange, 422, "cancellation-window-closed", "invoice " + id
                    + " was authorized more than 24 hours ago and can no longer be cancelled");
        } else {
            invoice.view().put("status", "CANCELLED");
            send(exchange, 200, "application/json", json.writeValueAsString(invoice.view()));
        }
    }

    private void createIssuer(HttpExchange exchange) throws IOException {
        JsonNode body = json.readTree(exchange.getRequestBody());
        String cnpj = digits(body.get("cnpj").asText());
        if (issuersByCnpj.containsKey(cnpj)) {
            problem(exchange, 409, "duplicate-issuer", "an issuer with CNPJ " + cnpj + " already exists");
            return;
        }
        issuerRegistrations++;
        UUID id = UUID.randomUUID();
        issuersByCnpj.put(cnpj, id);
        ObjectNode view = ((ObjectNode) body.deepCopy()).put("id", id.toString());
        send(exchange, 201, "application/json", json.writeValueAsString(view));
    }

    private void findIssuer(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getRawQuery();
        String cnpj = query == null || !query.startsWith("cnpj=") ? ""
                : digits(URLDecoder.decode(query.substring(5), StandardCharsets.UTF_8));
        UUID id = issuersByCnpj.get(cnpj);
        if (id == null) {
            problem(exchange, 404, "issuer-not-found", "no issuer with CNPJ " + cnpj);
            return;
        }
        send(exchange, 200, "application/json", json.writeValueAsString(Map.of("id", id, "cnpj", cnpj)));
    }

    private void issue(HttpExchange exchange) throws IOException {
        JsonNode request = json.readTree(exchange.getRequestBody());
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        if (key == null || key.isBlank() || key.length() > 64) {
            problem(exchange, 400, "validation", "Idempotency-Key is required, at most 64 characters");
            return;
        }
        if (nextRefusal != null) {
            Refusal refusal = nextRefusal;
            nextRefusal = null;
            problem(exchange, refusal.status(), refusal.slug(), refusal.detail());
            return;
        }
        UUID issuerId = UUID.fromString(request.get("issuerId").asText());
        if (!issuersByCnpj.containsValue(issuerId)) {
            problem(exchange, 404, "issuer-not-found", "issuer " + issuerId + " does not exist");
            return;
        }
        String scoped = issuerId + ":" + key;
        Invoice earlier = invoicesByKey.get(scoped);
        if (earlier != null) {
            if (!earlier.request().equals(request)) {
                problem(exchange, 409, "idempotency-conflict", "Idempotency-Key " + key + " was used with another body");
                return;
            }
            send(exchange, 200, "application/json", json.writeValueAsString(earlier.view()));
            return;
        }
        long number = lastNumber.merge(issuerId, 1L, Long::sum);
        int series = request.get("series").asInt();
        UUID id = UUID.randomUUID();
        ObjectNode view = json.createObjectNode()
                .put("id", id.toString())
                .put("series", series)
                .put("number", number)
                .put("accessKey", String.format("412612%014d55%03d%09d1%08d0", 11_222_333_000_181L, series, number,
                        ThreadLocalRandom.current().nextInt(100_000_000)));
        view.set("items", request.get("items"));
        if (nextRejection != null) {
            view.put("status", "REJECTED").putNull("protocol");
            view.putObject("rejection").put("code", nextRejection.code()).put("reason", nextRejection.reason());
            nextRejection = null;
        } else {
            view.put("status", "AUTHORIZED").put("protocol", "141260000000001").putNull("rejection");
        }
        Invoice invoice = new Invoice(id, issuerId, key, request, view);
        invoicesByKey.put(scoped, invoice);
        invoices.put(id, invoice);
        creations++;
        send(exchange, 201, "application/json", json.writeValueAsString(view));
    }

    private static String digits(String value) {
        return value.replaceAll("\\D", "");
    }

    private void problem(HttpExchange exchange, int status, String slug, String detail) throws IOException {
        send(exchange, status, "application/problem+json", json.writeValueAsString(Map.of(
                "type", "https://talao.dev/problems/" + slug, "status", status, "detail", detail)));
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
