package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import dev.balaio.orders.IntegrationTestBase;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/** The default test context has no {@code orders.talao.url}: invoicing is off. */
class InvoicingOffTest extends IntegrationTestBase {

    @Autowired
    ApplicationContext context;

    @Test
    void noListenerWhenTalaoUrlIsEmpty() {
        assertThat(context.getBeanNamesForType(OrderConfirmedInvoiceListener.class)).isEmpty();
        assertThat(context.getBeanNamesForType(InvoiceIssuer.class)).isEmpty();
        assertThat(context.getBeanNamesForType(TalaoClient.class)).isEmpty();
    }

    @Test
    void invoicesAbsentWhenInvoicingIsOff() {
        UUID order = order(4590, 1);
        jdbc.sql("UPDATE customer_order SET status = 'CONFIRMED' WHERE id = :id").param("id", order).update();

        assertThat(getOrder(order).has("invoices")).isFalse();
    }
}
