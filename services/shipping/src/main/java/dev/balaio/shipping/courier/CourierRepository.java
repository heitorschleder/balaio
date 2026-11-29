package dev.balaio.shipping.courier;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class CourierRepository {

    private final JdbcClient jdbc;

    CourierRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(UUID id, String name, String keyHash, String keyHint) {
        jdbc.sql("INSERT INTO courier (id, name, api_key_hash, key_hint) VALUES (:id, :name, :hash, :hint)")
                .param("id", id).param("name", name).param("hash", keyHash).param("hint", keyHint).update();
    }

    Optional<Courier> findByKeyHash(String keyHash) {
        return jdbc.sql("SELECT id, name FROM courier WHERE api_key_hash = :h").param("h", keyHash)
                .query(Courier.class).optional();
    }
}
