package dev.balaio.shipping.courier;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.balaio.shipping.shipment.FailureReason;
import dev.balaio.shipping.shipment.Shipment;
import dev.balaio.shipping.shipment.ShipmentItems;
import dev.balaio.shipping.shipment.ShipmentRepository;
import dev.balaio.shipping.tracking.PositionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The courier app's API, authenticated with a courier key. */
@RestController
@RequestMapping("/courier/shipments")
@Validated
class CourierController {

    /**
     * A shipment waiting for a courier: the seller and the destination district. No street and no
     * tracking code: the code follows the package live, so only the courier who claims it gets it.
     */
    record AvailableShipment(UUID id, String sellerName, String district, String city, String state, int itemCount,
            Instant readySince) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Address(String recipient, String street, String number, String complement, String district, String city,
            String state, String postalCode) {}

    record Item(String sku, String title, int quantity) {}

    /** A shipment as its courier sees it, with the full delivery address. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CourierShipment(UUID id, String trackingCode, String status, String sellerName, Address address,
            List<Item> items, String failureReason, boolean returnToSeller, Instant updatedAt) {}

    record FailRequest(@NotNull FailureReason reason) {}

    record PositionsRequest(List<PositionService.PositionInput> positions) {}

    private final ShipmentWorkflow workflow;
    private final PositionService positions;
    private final ShipmentRepository shipments;
    private final ShipmentItems items;

    CourierController(ShipmentWorkflow workflow, PositionService positions, ShipmentRepository shipments,
            ShipmentItems items) {
        this.workflow = workflow;
        this.positions = positions;
        this.shipments = shipments;
        this.items = items;
    }

    @GetMapping("/available")
    List<AvailableShipment> available(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return shipments.readyForPickup(limit).stream()
                .map(s -> new AvailableShipment(s.id(), s.sellerName(), s.district(), s.city(), s.state(),
                        items.of(s).stream().mapToInt(i -> i.quantity()).sum(), s.updatedAt()))
                .toList();
    }

    @GetMapping
    List<CourierShipment> mine(@RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return shipments.activeFor(courier.id()).stream().map(this::view).toList();
    }

    @GetMapping("/{id}")
    CourierShipment get(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return view(workflow.mine(id, courier));
    }

    @PostMapping("/{id}/claim")
    CourierShipment claim(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return view(workflow.claim(id, courier));
    }

    @PostMapping("/{id}/release")
    CourierShipment release(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return view(workflow.release(id, courier));
    }

    @PostMapping("/{id}/pickup")
    CourierShipment pickUp(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return view(workflow.pickUp(id, courier));
    }

    @PostMapping("/{id}/deliver")
    CourierShipment deliver(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier) {
        return view(workflow.deliver(id, courier));
    }

    @PostMapping("/{id}/fail")
    CourierShipment fail(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier,
            @Valid @RequestBody FailRequest request) {
        return view(workflow.fail(id, courier, request.reason()));
    }

    /** GPS points recorded by the app while the package is on its way; resending a batch is harmless. */
    @PostMapping("/{id}/positions")
    PositionService.Result positions(@PathVariable UUID id, @RequestAttribute(Courier.ATTRIBUTE) Courier courier,
            @RequestBody PositionsRequest request) {
        return positions.record(id, courier, request.positions());
    }

    private CourierShipment view(Shipment s) {
        var address = new Address(s.recipient(), s.street(), s.number(), s.complement(), s.district(), s.city(), s.state(),
                s.postalCode());
        var lines = items.of(s).stream().map(i -> new Item(i.sku(), i.title(), i.quantity())).toList();
        return new CourierShipment(s.id(), s.trackingCode(), s.status().name(), s.sellerName(), address, lines,
                s.failureReason(), s.returnToSeller(), s.updatedAt());
    }
}
