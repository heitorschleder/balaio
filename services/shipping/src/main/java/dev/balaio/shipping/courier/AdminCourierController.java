package dev.balaio.shipping.courier;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Operator API: register couriers. The API key is shown once, in this response. */
@RestController
class AdminCourierController {

    record CreateCourier(@NotBlank @Size(max = 80) String name) {}

    record CreatedCourier(UUID id, String name, String apiKey, String keyHint) {}

    private final CourierRepository couriers;

    AdminCourierController(CourierRepository couriers) {
        this.couriers = couriers;
    }

    @PostMapping("/admin/couriers")
    @ResponseStatus(HttpStatus.CREATED)
    CreatedCourier create(@Valid @RequestBody CreateCourier request) {
        UUID id = UUID.randomUUID();
        String key = CourierKeys.generate();
        String name = request.name().strip();
        couriers.insert(id, name, CourierKeys.hash(key), CourierKeys.hint(key));
        return new CreatedCourier(id, name, key, CourierKeys.hint(key));
    }
}
