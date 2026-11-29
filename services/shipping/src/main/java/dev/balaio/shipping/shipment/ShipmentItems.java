package dev.balaio.shipping.shipment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.stereotype.Component;

/** Reads the items JSON stored on a shipment. */
@Component
public class ShipmentItems {

    private static final TypeReference<List<OrderConfirmed.Item>> ITEMS = new TypeReference<>() {};

    private final ObjectMapper json;

    public ShipmentItems(ObjectMapper json) {
        this.json = json;
    }

    public List<OrderConfirmed.Item> of(Shipment shipment) {
        try {
            return json.readValue(shipment.items(), ITEMS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("shipment " + shipment.id() + " has unreadable items", e);
        }
    }
}
