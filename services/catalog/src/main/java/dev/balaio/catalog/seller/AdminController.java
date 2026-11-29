package dev.balaio.catalog.seller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operator API. {@link AdminAuthInterceptor} checks the operator token first. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    public record CreateSellerRequest(
            @NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]{2,49}$", message = "must be 3 to 50 lowercase letters, digits or dashes") String slug,
            @NotBlank @Size(max = 100) String name) {}

    private final SellerService sellers;

    public AdminController(SellerService sellers) {
        this.sellers = sellers;
    }

    @PostMapping("/sellers")
    ResponseEntity<SellerService.CreatedSeller> createSeller(@Valid @RequestBody CreateSellerRequest request) {
        var created = sellers.create(request.slug(), request.name());
        return ResponseEntity.created(URI.create("/sellers/" + created.seller().slug())).body(created);
    }
}
