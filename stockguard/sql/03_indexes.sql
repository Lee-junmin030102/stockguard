CREATE INDEX IF NOT EXISTS idx_orders_user_status_ordered_at
    ON orders (user_id, order_status, ordered_at DESC);

CREATE INDEX IF NOT EXISTS idx_orders_store_ordered_at
    ON orders (store_id, ordered_at DESC);

CREATE INDEX IF NOT EXISTS idx_order_items_order_id
    ON order_items (order_id);

CREATE INDEX IF NOT EXISTS idx_order_items_product_id
    ON order_items (product_id);

CREATE INDEX IF NOT EXISTS idx_cart_reservations_status_expires_at
    ON cart_reservations (status, expires_at);

CREATE INDEX IF NOT EXISTS idx_store_inventory_product_id
    ON store_inventory (product_id);

ANALYZE;