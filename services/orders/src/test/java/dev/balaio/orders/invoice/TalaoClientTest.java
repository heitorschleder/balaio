package dev.balaio.orders.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.balaio.orders.OrdersProperties;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TalaoClientTest {

    private static final FakeTalao TALAO = new FakeTalao();

    private final TalaoClient client = client(TALAO.url());

    private static TalaoClient client(String url) {
        return new TalaoClient(new OrdersProperties(null, null, null, null, new OrdersProperties.Talao(url)));
    }

    private static FiscalProfile profile(String cnpj) {
        return new FiscalProfile(UUID.randomUUID(), cnpj, "Casa Teste Ltda (sample data)", "0012345670011", "MG",
                "SIMPLES_NACIONAL", null);
    }

    private static TalaoClient.IssueRequest request(UUID issuerId) {
        return new TalaoClient.IssueRequest(issuerId, 1, new TalaoClient.Recipient("52998224725", "Ana Lima", "PR"),
                List.of(new TalaoClient.Item("SKU-1", "Café 500 g", "09012100", "6102", 2, 4590, 0)));
    }

    @BeforeEach
    void reset() {
        TALAO.reset();
    }

    @Test
    void registersAnIssuer() {
        String cnpj = FakeTalao.newCnpj();

        UUID id = client.registerIssuer(profile(cnpj));

        assertThat(id).isEqualTo(TALAO.issuerId(cnpj));
    }

    @Test
    void duplicateIssuerIsFoundByCnpj() {
        String cnpj = FakeTalao.newCnpj();
        UUID existing = TALAO.addIssuer(cnpj);
        int registrations = TALAO.issuerRegistrations();

        assertThat(client.registerIssuer(profile(cnpj))).isEqualTo(existing);
        assertThat(TALAO.issuerRegistrations()).isEqualTo(registrations);
    }

    @Test
    void issuingTwiceWithTheSameKeyReturnsTheSameInvoice() {
        UUID issuer = TALAO.addIssuer(FakeTalao.newCnpj());
        String key = UUID.randomUUID().toString();

        TalaoClient.TalaoInvoice first = client.issue(issuer, key, request(issuer));
        TalaoClient.TalaoInvoice second = client.issue(issuer, key, request(issuer));

        assertThat(second).isEqualTo(first);
        assertThat(first.status()).isEqualTo("AUTHORIZED");
        assertThat(first.series()).isEqualTo(1);
        assertThat(first.number()).isEqualTo(1);
        assertThat(first.accessKey()).matches("\\d{44}");
        assertThat(first.rejection()).isNull();
        assertThat(TALAO.creations(key)).isEqualTo(1);
    }

    @Test
    void rejectionCarriesItsCode() {
        UUID issuer = TALAO.addIssuer(FakeTalao.newCnpj());
        TALAO.rejectNextWith(203, "item 1: CFOP 5102 is for a recipient in the issuer's state");

        TalaoClient.TalaoInvoice invoice = client.issue(issuer, UUID.randomUUID().toString(), request(issuer));

        assertThat(invoice.status()).isEqualTo("REJECTED");
        assertThat(invoice.rejection()).isEqualTo(
                new TalaoClient.Rejection(203, "item 1: CFOP 5102 is for a recipient in the issuer's state"));
    }

    @Test
    void talaoDownIsUnavailable() {
        TALAO.down(true);
        assertThatThrownBy(() -> client.registerIssuer(profile(FakeTalao.newCnpj())))
                .isInstanceOf(TalaoUnavailableException.class);
        assertThatThrownBy(() -> client.issue(UUID.randomUUID(), "k", request(UUID.randomUUID())))
                .isInstanceOf(TalaoUnavailableException.class);

        // Nothing listening at all.
        assertThatThrownBy(() -> client("http://127.0.0.1:1").registerIssuer(profile(FakeTalao.newCnpj())))
                .isInstanceOf(TalaoUnavailableException.class);
    }

    @Test
    void a422IsRefusedWithTalaosDetail() {
        UUID issuer = TALAO.addIssuer(FakeTalao.newCnpj());
        TALAO.refuseNextWith(422, "items[0].ncm must not be blank");

        assertThatThrownBy(() -> client.issue(issuer, UUID.randomUUID().toString(), request(issuer)))
                .isInstanceOfSatisfying(TalaoRefusedException.class,
                        e -> assertThat(e.detail()).isEqualTo("items[0].ncm must not be blank"));
    }

    @Test
    void a404ThatIsNotATalaoProblemIsUnavailable() {
        UUID issuer = TALAO.addIssuer(FakeTalao.newCnpj());
        TALAO.notTalao(true);

        assertThatThrownBy(() -> client.issue(issuer, UUID.randomUUID().toString(), request(issuer)))
                .isInstanceOf(TalaoUnavailableException.class);
        assertThatThrownBy(() -> client.registerIssuer(profile(FakeTalao.newCnpj())))
                .isInstanceOf(TalaoUnavailableException.class);
        assertThatThrownBy(() -> client.xml(UUID.randomUUID())).isInstanceOf(TalaoUnavailableException.class);
    }

    @Test
    void anUnknownIssuerIsATalao404() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> client.issue(unknown, UUID.randomUUID().toString(), request(unknown)))
                .isInstanceOfSatisfying(TalaoRefusedException.class, e -> assertThat(e.status()).isEqualTo(404));
    }

    @Test
    void servesTheXml() {
        UUID issuer = TALAO.addIssuer(FakeTalao.newCnpj());
        var invoice = client.issue(issuer, UUID.randomUUID().toString(), request(issuer));

        assertThat(new String(client.xml(invoice.id()), StandardCharsets.UTF_8)).contains(invoice.accessKey());
        assertThatThrownBy(() -> client.xml(UUID.randomUUID())).isInstanceOf(TalaoRefusedException.class);
    }
}
