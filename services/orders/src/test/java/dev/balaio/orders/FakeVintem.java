package dev.balaio.orders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.vintem.sdk.VintemJson;
import dev.vintem.sdk.model.CardSummary;
import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.model.PaymentMethod;
import dev.vintem.sdk.model.PaymentPage;
import dev.vintem.sdk.model.PaymentStatus;
import dev.vintem.sdk.model.PixDetails;
import dev.vintem.sdk.model.RiskAssessment;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The parts of the vintem payments API the orders service uses, in memory: card authorize, capture,
 * void and refund, Pix charges, reads and the payment list, with vintem's idempotency rules. Switches
 * make it fail the way the real one can.
 */
public final class FakeVintem {

    private static final Pattern PAYMENT_PATH = Pattern.compile("^/payments/([0-9a-f-]{36})(/capture|/void|/refunds)?$");

    private record Stored(String requestHash, int status, String body) {}

    private final ObjectMapper json = VintemJson.newObjectMapper();
    private final HttpServer server;
    private final Map<UUID, Payment> payments = new LinkedHashMap<>();
    private final Map<String, Stored> idempotency = new HashMap<>();
    private final List<String> refunds = new ArrayList<>();
    private int created;
    private int captures;
    private int voids;
    private boolean down;
    private boolean failCaptures;
    private int responsesToDrop;
    private final List<Gate> gates = new ArrayList<>();

    /** Holds the next request matching a method and path until the test releases it. */
    public static final class Gate {
        private final String method;
        private final String path;
        private final CountDownLatch arrived = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        private Gate(String method, String path) {
            this.method = method;
            this.path = path;
        }

        /** Waits until the request has reached the fake (it is not processed yet). */
        public void awaitArrived() throws InterruptedException {
            if (!arrived.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError(method + " " + path + " never arrived");
            }
        }

        public void release() {
            released.countDown();
        }
    }

    public FakeVintem() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public synchronized void reset() {
        payments.clear();
        idempotency.clear();
        refunds.clear();
        created = captures = voids = responsesToDrop = 0;
        gates.forEach(Gate::release);
        gates.clear();
        down = failCaptures = false;
    }

    /** Every request answers 503. */
    public synchronized void down(boolean down) {
        this.down = down;
    }

    public synchronized void failCaptures(boolean fail) {
        this.failCaptures = fail;
    }

    /** The next {@code n} requests are processed but the connection closes before the response. */
    public synchronized void dropResponses(int n) {
        this.responsesToDrop = n;
    }

    public synchronized Gate pause(String method, String path) {
        Gate gate = new Gate(method, path);
        gates.add(gate);
        return gate;
    }

    private synchronized Gate takeGate(HttpExchange exchange) {
        for (Gate gate : gates) {
            if (gate.method.equals(exchange.getRequestMethod()) && gate.path.equals(exchange.getRequestURI().getPath())) {
                gates.remove(gate);
                return gate;
            }
        }
        return null;
    }

    public synchronized int createdPayments() {
        return created;
    }

    public synchronized int captures() {
        return captures;
    }

    public synchronized int voids() {
        return voids;
    }

    public synchronized List<String> refunds() {
        return List.copyOf(refunds);
    }

    public synchronized Payment payment(UUID id) {
        return payments.get(id);
    }

    public synchronized List<Payment> all() {
        return List.copyOf(payments.values());
    }

    /** The payer's bank pays a pending Pix charge. */
    public synchronized Payment payPix(UUID id) {
        Payment p = payments.get(id);
        Payment paid = copy(p, PaymentStatus.PAID, p.amountMinor(), 0);
        payments.put(id, paid);
        return paid;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            byte[] body = exchange.getRequestBody().readAllBytes();
            Gate gate = takeGate(exchange);
            if (gate != null) {
                gate.arrived.countDown();
                try {
                    gate.released.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Reply reply;
            boolean drop;
            synchronized (this) {
                reply = down ? problem(503, "service-unavailable", "sandbox is down") : route(exchange, body);
                drop = responsesToDrop > 0;
                if (drop) {
                    responsesToDrop--;
                }
            }
            if (drop) {
                return; // closing the exchange without a response resets the connection
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type",
                    reply.status() < 300 ? "application/json" : "application/problem+json");
            if (reply.replayed()) {
                exchange.getResponseHeaders().set("Idempotent-Replayed", "true");
            }
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private record Reply(int status, String body, boolean replayed) {}

    /**
     * The merchant refunds part or all of a paid payment outside Balaio (Prosa, the dashboard): not counted in
     * {@link #refunds()}, which lists only the refunds Balaio asked for.
     */
    public synchronized Payment refundExternally(UUID id, long amountMinor) {
        return put(refunded(payments.get(id), amountMinor));
    }

    private static Payment refunded(Payment p, long amountMinor) {
        long refunded = p.refundedMinor() + amountMinor;
        PaymentStatus status = refunded >= p.capturedMinor() ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
        return copy(p, status, p.capturedMinor(), refunded);
    }

    private Reply route(HttpExchange exchange, byte[] body) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        if (method.equals("GET") && path.equals("/payments")) {
            return list(exchange.getRequestURI().getQuery());
        }
        if (method.equals("GET")) {
            Matcher m = PAYMENT_PATH.matcher(path);
            if (m.matches() && m.group(2) == null && payments.containsKey(UUID.fromString(m.group(1)))) {
                return ok(payments.get(UUID.fromString(m.group(1))));
            }
            return problem(404, "not-found", "no such payment");
        }
        String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
        if (key == null) {
            return problem(400, "validation", "Idempotency-Key is required");
        }
        String hash = path + "\n" + new String(body, StandardCharsets.UTF_8);
        Stored stored = idempotency.get(key);
        if (stored != null) {
            if (!stored.requestHash().equals(hash)) {
                return problem(409, "idempotency-conflict", "key " + key + " was used with another request");
            }
            return new Reply(stored.status(), stored.body(), true);
        }
        Reply reply = perform(path, body);
        if (reply.status() != 503) {
            idempotency.put(key, new Stored(hash, reply.status(), reply.body()));
        }
        return reply;
    }

    private Reply perform(String path, byte[] body) throws IOException {
        JsonNode in = body.length == 0 ? json.createObjectNode() : json.readTree(body);
        Instant now = Instant.now();
        if (path.equals("/payments/card")) {
            String number = in.path("card").path("number").asText();
            if (number.length() < 12) {
                return problem(422, "validation", "card.number is not a valid card number");
            }
            boolean declined = number.endsWith("0005");
            var payment = new Payment(UUID.randomUUID(), PaymentMethod.CARD,
                    declined ? PaymentStatus.DECLINED : PaymentStatus.AUTHORIZED, UUID.randomUUID(),
                    in.path("amountMinor").asLong(), in.path("currency").asText(), 0, 0,
                    in.path("description").asText(), declined ? "do_not_honor" : null, new RiskAssessment(0, List.of()),
                    new CardSummary(number.substring(number.length() - 4)), null, now, now);
            payments.put(payment.id(), payment);
            created++;
            return created(payment);
        }
        if (path.equals("/payments/pix")) {
            int expiresIn = in.path("expiresInSeconds").asInt(1800);
            String txid = UUID.randomUUID().toString().replace("-", "").substring(0, 25);
            var payment = new Payment(UUID.randomUUID(), PaymentMethod.PIX, PaymentStatus.PENDING, UUID.randomUUID(),
                    in.path("amountMinor").asLong(), in.path("currency").asText(), 0, 0,
                    in.path("description").asText(), null, null, null,
                    new PixDetails(txid, "00020126sandbox" + txid, now.plusSeconds(expiresIn)), now, now);
            payments.put(payment.id(), payment);
            created++;
            return created(payment);
        }
        Matcher m = PAYMENT_PATH.matcher(path);
        if (!m.matches() || m.group(2) == null || !payments.containsKey(UUID.fromString(m.group(1)))) {
            return problem(404, "not-found", "no such payment");
        }
        UUID id = UUID.fromString(m.group(1));
        Payment p = payments.get(id);
        switch (m.group(2)) {
            case "/capture" -> {
                if (failCaptures) {
                    return problem(503, "ledger-unavailable", "the ledger is not answering");
                }
                if (p.status() != PaymentStatus.AUTHORIZED) {
                    return problem(409, "invalid-state", "payment is " + p.status());
                }
                captures++;
                return ok(put(copy(p, PaymentStatus.CAPTURED, p.amountMinor(), 0)));
            }
            case "/void" -> {
                if (p.status() != PaymentStatus.AUTHORIZED) {
                    return problem(409, "invalid-state", "payment is " + p.status());
                }
                voids++;
                return ok(put(copy(p, PaymentStatus.VOIDED, 0, 0)));
            }
            default -> {
                if (p.status() != PaymentStatus.CAPTURED && p.status() != PaymentStatus.PAID
                        && p.status() != PaymentStatus.PARTIALLY_REFUNDED) {
                    return problem(409, "invalid-state", "payment is " + p.status());
                }
                long amount = in.path("amountMinor").asLong();
                refunds.add(id + ":" + amount);
                return ok(put(refunded(p, amount)));
            }
        }
    }

    private Reply list(String query) throws IOException {
        Map<String, String> params = new HashMap<>();
        if (query != null) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                params.put(kv[0], kv.length > 1 ? kv[1] : "");
            }
        }
        int limit = Integer.parseInt(params.getOrDefault("limit", "20"));
        List<Payment> newestFirst = new ArrayList<>(payments.values()).reversed();
        int start = 0;
        if (params.containsKey("startingAfter")) {
            UUID after = UUID.fromString(params.get("startingAfter"));
            for (int i = 0; i < newestFirst.size(); i++) {
                if (newestFirst.get(i).id().equals(after)) {
                    start = i + 1;
                }
            }
        }
        int end = Math.min(newestFirst.size(), start + limit);
        var page = new PaymentPage(newestFirst.subList(start, end), end < newestFirst.size());
        return new Reply(200, json.writeValueAsString(page), false);
    }

    private Payment put(Payment p) {
        payments.put(p.id(), p);
        return p;
    }

    private static Payment copy(Payment p, PaymentStatus status, long captured, long refunded) {
        return new Payment(p.id(), p.method(), status, p.merchantId(), p.amountMinor(), p.currency(), captured,
                refunded, p.description(), p.declineReason(), p.risk(), p.card(), p.pix(), p.createdAt(), Instant.now());
    }

    private Reply ok(Payment p) throws IOException {
        return new Reply(200, json.writeValueAsString(p), false);
    }

    private Reply created(Payment p) throws IOException {
        return new Reply(201, json.writeValueAsString(p), false);
    }

    private Reply problem(int status, String code, String detail) throws IOException {
        var body = Map.of("type", "https://vintem.dev/problems/" + code, "status", status, "detail", detail);
        return new Reply(status, json.writeValueAsString(body), false);
    }
}
