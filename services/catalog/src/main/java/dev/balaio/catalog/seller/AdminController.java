package dev.balaio.catalog.seller;

import dev.balaio.catalog.error.CatalogException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operator API, guarded by one shared token ({@code CATALOG_ADMIN_TOKEN}). Without a token it does not exist. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    public record CreateSellerRequest(
            @NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]{2,49}$", message = "must be 3 to 50 lowercase letters, digits or dashes") String slug,
            @NotBlank @Size(max = 100) String name) {}

    private final SellerService sellers;
    private final byte[] adminToken;

    public AdminController(SellerService sellers, @Value("${catalog.admin-token:}") String adminToken) {
        this.sellers = sellers;
        this.adminToken = adminToken.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/sellers")
    ResponseEntity<SellerService.CreatedSeller> createSeller(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody CreateSellerRequest request) {
        requireOperator(authorization);
        var created = sellers.create(request.slug(), request.name());
        return ResponseEntity.created(URI.create("/sellers/" + created.seller().slug())).body(created);
    }

    private void requireOperator(String authorization) {
        if (adminToken.length == 0) {
            throw CatalogException.notFound("no such endpoint");
        }
        String presented = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring("Bearer ".length()) : "";
        if (!MessageDigest.isEqual(adminToken, presented.getBytes(StandardCharsets.UTF_8))) {
            throw CatalogException.unauthenticated("send the operator token as 'Authorization: Bearer <token>'");
        }
    }
}
