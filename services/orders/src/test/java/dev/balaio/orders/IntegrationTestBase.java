package dev.balaio.orders;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One Postgres 16 container and in-memory fakes of the catalog and of vintem, shared by every
 * integration test in the JVM. Tests isolate themselves with fresh products, carts and orders.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"orders.admin-token=" + IntegrationTestBase.ADMIN_TOKEN,
                "orders.vintem.api-key=vk_test_OrdersTestKey",
                "orders.vintem.webhook-secret=" + IntegrationTestBase.WEBHOOK_SECRET,
                // Tests drive the reconciler by hand.
                "orders.reconciler.enabled=false"})
public abstract class IntegrationTestBase {

    protected static final String ADMIN_TOKEN = "test-admin-token";
    protected static final String WEBHOOK_SECRET = "whsec_dGVzdC13ZWJob29rLXNlY3JldC1mb3Itb3JkZXJz";

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    protected static final FakeCatalog CATALOG = new FakeCatalog();
    protected static final FakeVintem VINTEM = new FakeVintem();

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void fakes(DynamicPropertyRegistry registry) {
        registry.add("orders.catalog.url", CATALOG::url);
        registry.add("orders.vintem.base-url", VINTEM::url);
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcClient jdbc;

    @BeforeEach
    void resetFakes() {
        CATALOG.down(false);
        VINTEM.reset();
    }

    /** A client for this app that returns 4xx/5xx responses instead of throwing. */
    protected RestClient api() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> {})
                .build();
    }
}
