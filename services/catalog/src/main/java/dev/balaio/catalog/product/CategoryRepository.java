package dev.balaio.catalog.product;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CategoryRepository {

    private final JdbcClient jdbc;

    public CategoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Category> findAll() {
        return jdbc.sql("SELECT slug, name FROM category ORDER BY position").query(Category.class).list();
    }

    public Optional<Category> find(String slug) {
        return jdbc.sql("SELECT slug, name FROM category WHERE slug = :slug").param("slug", slug)
                .query(Category.class).optional();
    }
}
