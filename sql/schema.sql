DROP TABLE IF EXISTS returns CASCADE;
DROP TABLE IF EXISTS order_items CASCADE;
DROP TABLE IF EXISTS orders CASCADE;
DROP TABLE IF EXISTS cart_reservations CASCADE;
DROP TABLE IF EXISTS stock_transfers CASCADE;
DROP TABLE IF EXISTS store_inventory CASCADE;
DROP TABLE IF EXISTS products CASCADE;
DROP TABLE IF EXISTS categories CASCADE;
DROP TABLE IF EXISTS stores CASCADE;
DROP TABLE IF EXISTS users CASCADE;

CREATE TABLE users (
    user_id         BIGSERIAL PRIMARY KEY,
    email           VARCHAR(100) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    name            VARCHAR(50)  NOT NULL,
    role            VARCHAR(20)  NOT NULL DEFAULT 'CUSTOMER'
                    CHECK (role IN ('CUSTOMER', 'MANAGER')),
    gender          VARCHAR(10)  NOT NULL
                    CHECK (gender IN ('F', 'M', 'OTHER')),
    birth_date      DATE         NOT NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE stores (
    store_id        BIGSERIAL PRIMARY KEY,
    store_name      VARCHAR(100) NOT NULL UNIQUE,
    region          VARCHAR(50)  NOT NULL,
    address         VARCHAR(255) NOT NULL,
    phone           VARCHAR(20)  NOT NULL,
    latitude        NUMERIC(9, 6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude       NUMERIC(9, 6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE categories (
    category_id     BIGSERIAL PRIMARY KEY,
    category_name   VARCHAR(50)  NOT NULL UNIQUE,
    is_periodic     BOOLEAN      NOT NULL DEFAULT FALSE,
    description     VARCHAR(255)
);

CREATE TABLE products (
    product_id      BIGSERIAL PRIMARY KEY,
    category_id     BIGINT       NOT NULL REFERENCES categories(category_id) ON DELETE RESTRICT,
    product_name    VARCHAR(120) NOT NULL,
    unit_price      NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    description     TEXT,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE store_inventory (
    inventory_id    BIGSERIAL PRIMARY KEY,
    store_id        BIGINT       NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    product_id      BIGINT       NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    stock_qty       INTEGER      NOT NULL DEFAULT 0 CHECK (stock_qty >= 0),
    reserved_qty    INTEGER      NOT NULL DEFAULT 0 CHECK (reserved_qty >= 0),
    safety_stock    INTEGER      NOT NULL DEFAULT 10 CHECK (safety_stock >= 0),
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_store_product UNIQUE (store_id, product_id),
    CONSTRAINT chk_stock_ge_reserved CHECK (stock_qty >= reserved_qty)
);

CREATE TABLE stock_transfers (
    transfer_id     BIGSERIAL PRIMARY KEY,
    from_store_id   BIGINT       NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    to_store_id     BIGINT       NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    product_id      BIGINT       NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    transfer_qty    INTEGER      NOT NULL CHECK (transfer_qty > 0),
    status          VARCHAR(20)  NOT NULL DEFAULT 'COMPLETED'
                    CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    memo            VARCHAR(255),
    requested_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at    TIMESTAMP,

    CONSTRAINT chk_different_stores CHECK (from_store_id <> to_store_id)
);

CREATE TABLE cart_reservations (
    reservation_id  BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    store_id        BIGINT       NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    product_id      BIGINT       NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    reserved_qty    INTEGER      NOT NULL CHECK (reserved_qty > 0),
    status          VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
                    CHECK (status IN ('ACTIVE', 'ORDERED', 'EXPIRED', 'CANCELLED')),
    expires_at      TIMESTAMP    NOT NULL,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE orders (
    order_id        BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    store_id        BIGINT       NOT NULL REFERENCES stores(store_id) ON DELETE RESTRICT,
    total_amount    NUMERIC(12, 2) NOT NULL CHECK (total_amount >= 0),
    order_status    VARCHAR(20)  NOT NULL DEFAULT 'PAID'
                    CHECK (order_status IN ('PENDING', 'PAID', 'CANCELLED', 'PARTIAL_RETURNED', 'RETURNED')),
    ordered_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE order_items (
    order_item_id   BIGSERIAL PRIMARY KEY,
    order_id        BIGINT       NOT NULL REFERENCES orders(order_id) ON DELETE CASCADE,
    product_id      BIGINT       NOT NULL REFERENCES products(product_id) ON DELETE RESTRICT,
    quantity        INTEGER      NOT NULL CHECK (quantity > 0),
    unit_price      NUMERIC(12, 2) NOT NULL CHECK (unit_price >= 0),
    line_amount     NUMERIC(12, 2) NOT NULL CHECK (line_amount >= 0)
);

CREATE TABLE returns (
    return_id       BIGSERIAL PRIMARY KEY,
    order_item_id   BIGINT       NOT NULL REFERENCES order_items(order_item_id) ON DELETE RESTRICT,
    return_qty      INTEGER      NOT NULL CHECK (return_qty > 0),
    reason          VARCHAR(255) NOT NULL,
    return_status   VARCHAR(20)  NOT NULL DEFAULT 'APPROVED'
                    CHECK (return_status IN ('REQUESTED', 'APPROVED', 'REJECTED')),
    processed_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ============================================
-- Indexes (merged from 03_indexes.sql)
-- ============================================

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
