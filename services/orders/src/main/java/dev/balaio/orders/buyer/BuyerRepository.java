package dev.balaio.orders.buyer;

import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class BuyerRepository {

    record Account(UUID id, String email, String name) {}

    record Credentials(Account account, String passwordHash) {}

    private final JdbcClient jdbc;

    BuyerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when the email is taken */
    boolean insert(Account account, String passwordHash) {
        try {
            jdbc.sql("INSERT INTO buyer_account (id, email, name, password_hash) VALUES (:id, :email, :name, :hash)")
                    .param("id", account.id()).param("email", account.email()).param("name", account.name())
                    .param("hash", passwordHash).update();
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    Optional<Credentials> credentials(String email) {
        return jdbc.sql("SELECT id, email, name, password_hash FROM buyer_account WHERE email = :email")
                .param("email", email)
                .query((rs, n) -> new Credentials(
                        new Account(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("name")),
                        rs.getString("password_hash")))
                .optional();
    }

    Optional<Account> find(UUID id) {
        return jdbc.sql("SELECT id, email, name FROM buyer_account WHERE id = :id").param("id", id)
                .query((rs, n) -> new Account(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("name")))
                .optional();
    }
}
