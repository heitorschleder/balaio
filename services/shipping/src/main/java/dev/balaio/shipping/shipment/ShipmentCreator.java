package dev.balaio.shipping.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Creates one READY_FOR_PICKUP shipment per seller package of a confirmed order, at most once. */
@Component
public class ShipmentCreator {

    private static final int CODE_ATTEMPTS = 3;

    private final ShipmentRepository shipments;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    public ShipmentCreator(ShipmentRepository shipments, ObjectMapper json, TransactionTemplate tx) {
        this.shipments = shipments;
        this.json = json;
        this.tx = tx;
    }

    /**
     * Returns how many shipments were created. Packages that already have a shipment are skipped, so
     * applying the same order twice creates nothing the second time. Joins the caller's transaction.
     */
    public int create(OrderConfirmed event) {
        return tx.execute(status -> {
            int created = 0;
            for (OrderConfirmed.Package pkg : event.packages()) {
                if (createOne(event, pkg)) {
                    created++;
                }
            }
            return created;
        });
    }

    private boolean createOne(OrderConfirmed event, OrderConfirmed.Package pkg) {
        String items = itemsJson(pkg);
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            UUID id = UUID.randomUUID();
            if (shipments.insert(id, TrackingCodes.generate(), event.orderId(), pkg, event.shippingAddress(), items)) {
                shipments.addEvent(id, ShipmentStatus.READY_FOR_PICKUP, null);
                return true;
            }
            if (shipments.exists(event.orderId(), pkg.sellerId())) {
                return false; // created by an earlier delivery of this order
            }
            // Otherwise the tracking code was taken: draw another one.
        }
        throw new IllegalStateException("no free tracking code after " + CODE_ATTEMPTS + " attempts");
    }

    private String itemsJson(OrderConfirmed.Package pkg) {
        try {
            return json.writeValueAsString(pkg.items());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
