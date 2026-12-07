package dev.balaio.orders.invoice;

import dev.balaio.orders.order.Order;
import dev.balaio.orders.order.OrderRepository;
import dev.balaio.orders.order.OrderStatus;
import dev.balaio.orders.order.ShippingAddress;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Issues one Talão invoice per seller package of a confirmed order, in the seller's name (each marketplace
 * seller invoices its own sale). A stored row is final, so running this again for the same order only fills
 * in the sellers still missing. The Talão call uses the order id as its Idempotency-Key, which Talão scopes
 * per issuer (= per seller): if the process dies after Talão answered and before the row is stored, the next
 * run gets the same invoice back instead of a second one.
 */
@Component
@ConditionalOnInvoicing
class InvoiceIssuer {

    static final String NO_TAX_ID = "NO_TAX_ID";
    static final String SELLER_NOT_SET_UP = "SELLER_NOT_SET_UP";
    static final String NO_NCM = "NO_NCM";
    /** The refund was recorded before {@code order.confirmed} was read: there is no sale left to invoice. */
    static final String ORDER_REFUNDED = "ORDER_REFUNDED";

    /**
     * Talão (like the NF-e) takes at most 60 characters for the recipient's name and an item's SKU; the
     * catalog allows longer SKUs (64).
     */
    private static final int MAX_TEXT = 60;
    private static final int SERIES = 1;

    private static final Logger log = LoggerFactory.getLogger(InvoiceIssuer.class);

    private final OrderRepository orders;
    private final InvoiceRepository invoices;
    private final TalaoClient talao;

    InvoiceIssuer(OrderRepository orders, InvoiceRepository invoices, TalaoClient talao) {
        this.orders = orders;
        this.invoices = invoices;
        this.talao = talao;
    }

    /**
     * @throws TalaoUnavailableException when Talão cannot be reached; the sellers already invoiced keep their
     *         rows and a later run picks up the rest
     */
    void issueFor(UUID orderId) {
        Order order = orders.find(orderId).orElse(null);
        if (order == null || (order.status() != OrderStatus.CONFIRMED && order.status() != OrderStatus.REFUNDED)) {
            log.warn("order {} is not a confirmed order here; no invoice", orderId);
            return;
        }
        boolean refunded = order.status() == OrderStatus.REFUNDED;
        for (List<OrderRepository.Line> lines : packages(orderId)) {
            UUID sellerId = lines.getFirst().sellerId();
            if (!invoices.exists(orderId, sellerId)) {
                StoredInvoice invoice = refunded
                        ? skipped(orderId, sellerId, ORDER_REFUNDED)
                        : issue(order, sellerId, lines);
                invoices.insert(invoice);
                log.info("order {} seller {}: invoice {} {}", orderId, sellerId, invoice.status(),
                        invoice.reason() == null ? "" : invoice.reason());
            }
        }
    }

    /** The order's lines grouped by seller, in the order {@code order.confirmed} lists its packages. */
    private List<List<OrderRepository.Line>> packages(UUID orderId) {
        Map<UUID, List<OrderRepository.Line>> bySeller = new LinkedHashMap<>();
        for (OrderRepository.Line line : orders.lines(orderId)) {
            bySeller.computeIfAbsent(line.sellerId(), id -> new ArrayList<>()).add(line);
        }
        return bySeller.values().stream()
                .sorted(Comparator.comparing((List<OrderRepository.Line> l) -> l.getFirst().sellerName())
                        .thenComparing(l -> l.getFirst().sellerId()))
                .toList();
    }

    private StoredInvoice issue(Order order, UUID sellerId, List<OrderRepository.Line> lines) {
        if (order.buyerTaxId() == null) {
            return skipped(order.id(), sellerId, NO_TAX_ID);
        }
        FiscalProfile profile = invoices.profile(sellerId).orElse(null);
        if (profile == null) {
            return skipped(order.id(), sellerId, SELLER_NOT_SET_UP);
        }
        if (lines.stream().anyMatch(line -> Ncm.forCategory(line.categorySlug()) == null)) {
            return skipped(order.id(), sellerId, NO_NCM);
        }
        // Every order with a CPF was placed after addresses became required (M3).
        ShippingAddress address = orders.shippingAddress(order.id()).orElseThrow();
        // Within the seller's state the sale is 5102, to another state 6102.
        String cfop = profile.uf().equals(address.state()) ? "5102" : "6102";
        var items = lines.stream()
                .map(line -> new TalaoClient.Item(cut(line.sku()), line.title(), Ncm.forCategory(line.categorySlug()), cfop,
                        line.quantity(), line.unitPriceMinor(), 0))
                .toList();
        String name = cut(order.buyerName());
        try {
            var recipient = new TalaoClient.Recipient(order.buyerTaxId(), name, address.state());
            TalaoClient.TalaoInvoice invoice;
            try {
                invoice = issueAs(issuerOf(profile), order.id(), recipient, items);
            } catch (TalaoRefusedException e) {
                if (e.status() != HttpStatus.NOT_FOUND.value() || profile.talaoIssuerId() == null) {
                    throw e;
                }
                // The only 404 of POST /invoices is an unknown issuer: Talão lost the one we stored
                // (its database was recreated). Register the seller again and issue under the new id.
                log.warn("Talão no longer knows issuer {} of seller {}; registering it again",
                        profile.talaoIssuerId(), sellerId);
                invoice = issueAs(register(profile), order.id(), recipient, items);
            }
            return stored(order.id(), sellerId, invoice);
        } catch (TalaoRefusedException e) {
            return new StoredInvoice(order.id(), sellerId, InvoiceStatus.FAILED, null, null, null, null, e.detail());
        }
    }

    /**
     * AUTHORIZED and REJECTED are stored as they are. Any other status can only come from a replay of an
     * invoice changed in Talão since (cancelled by hand): it is stored as FAILED, which no retry changes,
     * keeping Talão's id, number and access key so the invoice can still be found there.
     */
    private static StoredInvoice stored(UUID orderId, UUID sellerId, TalaoClient.TalaoInvoice invoice) {
        InvoiceStatus status;
        String reason;
        switch (invoice.status()) {
            case "AUTHORIZED" -> {
                status = InvoiceStatus.AUTHORIZED;
                reason = null;
            }
            case "REJECTED" -> {
                status = InvoiceStatus.REJECTED;
                reason = invoice.rejection() == null ? null
                        : invoice.rejection().code() + ": " + invoice.rejection().reason();
            }
            default -> {
                status = InvoiceStatus.FAILED;
                reason = "Talão returned the invoice as " + invoice.status();
            }
        }
        return new StoredInvoice(orderId, sellerId, status, invoice.id(), invoice.series(), invoice.number(),
                invoice.accessKey(), reason);
    }

    /**
     * {@code text} cut to Talão's {@link #MAX_TEXT} characters. Talão counts UTF-16 chars and refuses half an
     * emoji, so a cut that would split a surrogate pair drops the whole code point instead.
     */
    private static String cut(String text) {
        if (text.length() <= MAX_TEXT) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
        return text.substring(0, end).strip();
    }

    private TalaoClient.TalaoInvoice issueAs(UUID issuerId, UUID orderId, TalaoClient.Recipient recipient,
            List<TalaoClient.Item> items) {
        var request = new TalaoClient.IssueRequest(issuerId, SERIES, recipient, items);
        return talao.issue(issuerId, orderId.toString(), request);
    }

    private UUID issuerOf(FiscalProfile profile) {
        return profile.talaoIssuerId() != null ? profile.talaoIssuerId() : register(profile);
    }

    private UUID register(FiscalProfile profile) {
        UUID issuerId = talao.registerIssuer(profile);
        invoices.setIssuer(profile.sellerId(), issuerId);
        return issuerId;
    }

    private static StoredInvoice skipped(UUID orderId, UUID sellerId, String reason) {
        return new StoredInvoice(orderId, sellerId, InvoiceStatus.SKIPPED, null, null, null, null, reason);
    }
}
