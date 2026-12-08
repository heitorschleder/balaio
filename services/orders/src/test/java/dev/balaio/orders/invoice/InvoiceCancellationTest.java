package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import dev.vintem.sdk.model.Payment;
import dev.vintem.sdk.webhook.WebhookEvent;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A refunded order's invoices are cancelled in Talão, or marked as needing a return invoice (E3, ADR 0017). */
class InvoiceCancellationTest extends InvoicingTestBase {

    @Autowired
    InvoiceIssuer issuer;

    @Autowired
    InvoiceCanceller canceller;

    private UUID issuedOrder(UUID... sellers) {
        Item[] items = new Item[sellers.length];
        for (int i = 0; i < sellers.length; i++) {
            items[i] = new Item(sellers[i], "cafe", 4590, 1);
        }
        UUID order = placeOrder(CPF, "PR", items);
        confirmQuietly(order);
        issuer.issueFor(order);
        jdbc.sql("UPDATE customer_order SET status = 'REFUNDED' WHERE id = :id").param("id", order).update();
        return order;
    }

    @Test
    void refundCancelsAuthorizedInvoices() {
        UUID a = seller("PR");
        UUID b = seller("SP");
        UUID order = issuedOrder(a, b);

        canceller.cancelFor(order);

        assertThat(invoices(order)).allSatisfy(i -> {
            assertThat(i.status()).isEqualTo(InvoiceStatus.CANCELLED);
            assertThat(i.number()).isEqualTo(1L);
            assertThat(i.accessKey()).matches("\\d{44}");
        });
        assertThat(TALAO.cancellations()).contains(invoice(order, a).talaoInvoiceId() + ":Order refunded to the buyer");
    }

    @Test
    void closedWindowRecordsReturnInvoiceNeeded() {
        UUID a = seller("PR");
        UUID order = issuedOrder(a);
        TALAO.closeWindow(invoice(order, a).talaoInvoiceId());

        canceller.cancelFor(order);

        StoredInvoice stored = invoice(order, a);
        assertThat(stored.status()).isEqualTo(InvoiceStatus.RETURN_REQUIRED);
        assertThat(stored.reason()).contains("more than 24 hours");
    }

    @Test
    void alreadyCancelledInTalaoIsCancelledHere() {
        UUID a = seller("PR");
        UUID order = issuedOrder(a);
        TALAO.cancel(invoice(order, a).talaoInvoiceId()); // an operator cancelled it in Talão

        canceller.cancelFor(order);

        assertThat(invoice(order, a).status()).isEqualTo(InvoiceStatus.CANCELLED);
    }

    @Test
    void talaoDownIsRetried() {
        UUID a = seller("PR");
        UUID order = issuedOrder(a);
        TALAO.down(true);

        assertThatThrownBy(() -> canceller.cancelFor(order)).isInstanceOf(TalaoUnavailableException.class);
        assertThat(invoice(order, a).status()).isEqualTo(InvoiceStatus.AUTHORIZED);

        TALAO.down(false);
        canceller.cancelFor(order);
        assertThat(invoice(order, a).status()).isEqualTo(InvoiceStatus.CANCELLED);
    }

    @Test
    void redeliveryDoesNotCallTalaoAgain() {
        UUID a = seller("PR");
        UUID order = issuedOrder(a);
        canceller.cancelFor(order);
        int calls = TALAO.cancellations().size();

        canceller.cancelFor(order);

        assertThat(TALAO.cancellations()).hasSize(calls);
    }

    @Test
    void invoicesThatWereNeverAuthorizedAreLeftAlone() {
        UUID a = seller("PR");
        UUID order = placeOrder(null, "PR", new Item(a, "cafe", 4590, 1)); // no CPF: SKIPPED
        confirmQuietly(order);
        issuer.issueFor(order);
        jdbc.sql("UPDATE customer_order SET status = 'REFUNDED' WHERE id = :id").param("id", order).update();
        int calls = TALAO.cancellations().size();

        canceller.cancelFor(order);

        assertThat(invoice(order, a).status()).isEqualTo(InvoiceStatus.SKIPPED);
        assertThat(TALAO.cancellations()).hasSize(calls);
    }

    @Test
    void orderThatIsNotRefundedKeepsItsInvoices() {
        UUID a = seller("PR");
        UUID order = placeOrder(CPF, "PR", new Item(a, "cafe", 4590, 1));
        confirmQuietly(order);
        issuer.issueFor(order);
        int calls = TALAO.cancellations().size();

        canceller.cancelFor(order);

        assertThat(invoice(order, a).status()).isEqualTo(InvoiceStatus.AUTHORIZED);
        assertThat(TALAO.cancellations()).hasSize(calls);
    }

    @Test
    void paidThenRefundedOrderEndsWithCancelledInvoicesAndShowsThem() {
        UUID a = seller("PR");
        UUID order = placeOrder(CPF, "PR", new Item(a, "cafe", 4590, 1));
        assertThat(pay(order, "k1", card("4111111111111111")).getBody().get("status").asText()).isEqualTo("CONFIRMED");
        await().atMost(Duration.ofSeconds(30)).until(() -> invoices(order).size() == 1);
        Payment payment = VINTEM.all().getLast();

        sendWebhook(WebhookEvent.PAYMENT_REFUNDED, VINTEM.refundExternally(payment.id(), payment.capturedMinor()));

        await().atMost(Duration.ofSeconds(30)).until(() -> invoice(order, a).status() == InvoiceStatus.CANCELLED);
        var view = getOrder(order);
        assertThat(view.get("status").asText()).isEqualTo("REFUNDED");
        assertThat(view.get("invoices").get(0).get("status").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void orderRefundedBeforeItsInvoicesWereIssuedGetsNoInvoice() {
        UUID a = seller("PR");
        UUID order = placeOrder(CPF, "PR", new Item(a, "cafe", 4590, 1));
        jdbc.sql("UPDATE customer_order SET status = 'REFUNDED' WHERE id = :id").param("id", order).update();
        int created = TALAO.creations();

        issuer.issueFor(order); // order.confirmed read after the refund was already recorded

        StoredInvoice stored = invoice(order, a);
        assertThat(stored.status()).isEqualTo(InvoiceStatus.SKIPPED);
        assertThat(stored.reason()).isEqualTo("ORDER_REFUNDED");
        assertThat(TALAO.creations()).isEqualTo(created);
        assertThat(getOrder(order).get("invoices").get(0).get("status").asText()).isEqualTo("SKIPPED");
    }
}
