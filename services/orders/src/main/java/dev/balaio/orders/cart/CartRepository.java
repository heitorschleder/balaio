package dev.balaio.orders.cart;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CartRepository {

    public record Cart(UUID id, String status, UUID orderId) {}

    public record Item(UUID productId, int quantity) {}

    private final JdbcClient jdbc;

    public CartRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id) {
        jdbc.sql("INSERT INTO cart (id, status) VALUES (:id, 'OPEN')").param("id", id).update();
    }

    public Optional<Cart> find(UUID id) {
        return jdbc.sql("SELECT id, status, order_id FROM cart WHERE id = :id").param("id", id)
                .query(Cart.class).optional();
    }

    /** Locks the cart row until the transaction ends, so a checkout and an edit cannot interleave. */
    public Optional<Cart> lock(UUID id) {
        return jdbc.sql("SELECT id, status, order_id FROM cart WHERE id = :id FOR UPDATE").param("id", id)
                .query(Cart.class).optional();
    }

    public List<Item> items(UUID cartId) {
        return jdbc.sql("SELECT product_id, quantity FROM cart_item WHERE cart_id = :id ORDER BY added_at, product_id")
                .param("id", cartId).query(Item.class).list();
    }

    public void upsertItem(UUID cartId, UUID productId, int quantity) {
        jdbc.sql("""
                        INSERT INTO cart_item (cart_id, product_id, quantity) VALUES (:cart, :product, :quantity)
                        ON CONFLICT (cart_id, product_id) DO UPDATE SET quantity = EXCLUDED.quantity
                        """)
                .param("cart", cartId).param("product", productId).param("quantity", quantity).update();
        touch(cartId);
    }

    public void removeItem(UUID cartId, UUID productId) {
        jdbc.sql("DELETE FROM cart_item WHERE cart_id = :cart AND product_id = :product")
                .param("cart", cartId).param("product", productId).update();
        touch(cartId);
    }

    public void markCheckedOut(UUID cartId, UUID orderId) {
        jdbc.sql("UPDATE cart SET status = 'CHECKED_OUT', order_id = :order, updated_at = now() WHERE id = :id")
                .param("id", cartId).param("order", orderId).update();
    }

    private void touch(UUID cartId) {
        jdbc.sql("UPDATE cart SET updated_at = now() WHERE id = :id").param("id", cartId).update();
    }
}
