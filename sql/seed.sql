BEGIN;

TRUNCATE TABLE
    returns,
    order_items,
    orders,
    cart_reservations,
    stock_transfers,
    store_inventory,
    products,
    categories,
    stores,
    users
RESTART IDENTITY CASCADE;

INSERT INTO users (email, password_hash, name, role, gender, birth_date)
SELECT
    'user' || gs || '@stockguard.local',
    'hash_' || gs,
    '회원_' || gs,
    CASE WHEN gs <= 3 THEN 'MANAGER' ELSE 'CUSTOMER' END,
    CASE
        WHEN gs % 2 = 0 THEN 'F'
        ELSE 'M'
    END,
    DATE '1988-01-01' + ((gs * 137) % 5500)
FROM generate_series(1, 80) AS gs;

INSERT INTO stores (store_name, region, address, phone, latitude, longitude, is_active) VALUES
    ('강남1호점', '서울 강남구', '서울 강남구 테헤란로 101', '02-501-1001', 37.498095, 127.027610, TRUE),
    ('홍대2호점', '서울 마포구', '서울 마포구 양화로 160', '02-501-1002', 37.556890, 126.923674, TRUE),
    ('성수3호점', '서울 성동구', '서울 성동구 아차산로 88', '02-501-1003', 37.544581, 127.055961, TRUE),
    ('중앙물류센터', '경기 하남시', '경기 하남시 서하남로 210', '031-501-1004', 37.517450, 127.172800, TRUE);

INSERT INTO categories (category_name, is_periodic, description) VALUES
    ('주류/음료', FALSE, '맥주, 탄산음료, 생수 등'),
    ('생활용품', TRUE, '주기적 구매 빈도가 높은 생활/위생용품'),
    ('간편식품', FALSE, '스낵, 라면, 즉석식품 등'),
    ('문구/리빙', FALSE, '노트, 펜, 텀블러, 수납용품 등');

INSERT INTO products (category_id, product_name, unit_price, description, is_active) VALUES
    (1, '라거 맥주 500ml', 3500.00, '시원한 라거 맥주 캔', TRUE),
    (1, '에일 맥주 500ml', 4200.00, '향긋한 에일 맥주 캔', TRUE),
    (1, '천연 탄산수 500ml', 1500.00, '무당 스파클링 워터', TRUE),
    (1, '미네랄 생수 2L', 1200.00, '대용량 생수', TRUE),
    (2, '순면 위생용품 대형 16P', 6800.00, '월간 주기 구매 품목', TRUE),
    (2, '고농축 액체세제 2.5L', 12900.00, '의류 세탁용 세제', TRUE),
    (2, '3겹 화장지 30롤', 15900.00, '생활 필수 롤티슈', TRUE),
    (2, '항균 핸드워시 리필 1L', 5400.00, '거품형 손세정제 리필', TRUE),
    (3, '바삭 감자칩 오리지널', 2200.00, '감자 스낵', TRUE),
    (3, '얼큰 컵라면 6입', 5800.00, '간편 면류 묶음', TRUE),
    (3, '훈제 오징어 스낵', 3800.00, '안주용 건어물 스낵', TRUE),
    (4, '무선 젤펜 5색 세트', 4500.00, '필기용 볼펜 세트', TRUE),
    (4, '보온 텀블러 470ml', 18500.00, '스테인리스 텀블러', TRUE);

INSERT INTO store_inventory (store_id, product_id, stock_qty, reserved_qty, safety_stock)
SELECT
    s.store_id,
    p.product_id,
    CASE
        WHEN s.store_id = 4 THEN 500
        WHEN p.product_id IN (1, 2, 5) THEN 25
        ELSE 120
    END AS stock_qty,
    0 AS reserved_qty,
    CASE
        WHEN p.product_id IN (1, 2, 5) THEN 30
        ELSE 15
    END AS safety_stock
FROM stores s
CROSS JOIN products p;

INSERT INTO orders (user_id, store_id, total_amount, order_status, ordered_at)
SELECT
    CASE
        WHEN gs % 3 = 0 THEN
            ((SELECT MIN(user_id) FROM users WHERE role = 'CUSTOMER' AND gender = 'M')
             + ((gs * 7) % GREATEST(1, (SELECT COUNT(*) FROM users WHERE role = 'CUSTOMER' AND gender = 'M'))))
        WHEN gs % 3 = 1 THEN
            ((SELECT MIN(user_id) FROM users WHERE role = 'CUSTOMER' AND gender = 'F')
             + ((gs * 11) % GREATEST(1, (SELECT COUNT(*) FROM users WHERE role = 'CUSTOMER' AND gender = 'F'))))
        ELSE
            ((SELECT MIN(user_id) FROM users WHERE role = 'CUSTOMER')
             + (gs % GREATEST(1, (SELECT COUNT(*) FROM users WHERE role = 'CUSTOMER'))))
    END AS user_id,
    ((gs % 3) + 1) AS store_id,
    0.00 AS total_amount,
    CASE
        WHEN gs % 25 = 0 THEN 'PARTIAL_RETURNED'
        ELSE 'PAID'
    END AS order_status,
    CASE
        WHEN gs % 3 = 0 THEN
            (DATE_TRUNC('day', CURRENT_TIMESTAMP) - ((gs % 84) * INTERVAL '1 day'))
            - ((EXTRACT(DOW FROM (DATE_TRUNC('day', CURRENT_TIMESTAMP) - ((gs % 84) * INTERVAL '1 day')))::int - 5 + 7) % 7) * INTERVAL '1 day'
            + INTERVAL '20 hours'
        WHEN gs % 3 = 1 THEN
            DATE_TRUNC('day', CURRENT_TIMESTAMP) - (((gs % 3) * 28 + (gs % 5)) * INTERVAL '1 day') + INTERVAL '14 hours'
        ELSE
            CURRENT_TIMESTAMP - ((gs % 90) * INTERVAL '1 day') - ((gs % 12) * INTERVAL '1 hour')
    END AS ordered_at
FROM generate_series(1, 1200) AS gs;

INSERT INTO order_items (order_id, product_id, quantity, unit_price, line_amount)
SELECT
    o.order_id,
    prod.product_id,
    qty.quantity,
    prod.unit_price,
    (prod.unit_price * qty.quantity)::numeric(12, 2)
FROM orders o
JOIN users u ON o.user_id = u.user_id
CROSS JOIN LATERAL (
    SELECT
        CASE
            WHEN u.gender = 'M' AND EXTRACT(DOW FROM o.ordered_at) = 5 AND (o.order_id % 3 = 0) THEN
                CASE WHEN (o.order_id % 2 = 0) THEN 1 ELSE 2 END
            WHEN u.gender = 'F' AND (o.order_id % 3 = 1) THEN 5
            ELSE
                CASE
                    WHEN (o.order_id % 13) + 1 IN (1, 2) THEN 1
                    WHEN (o.order_id % 13) + 1 = 5 THEN 5
                    ELSE ((o.order_id % 13) + 1)
                END
        END AS product_id
) p_pick
JOIN products prod ON prod.product_id = p_pick.product_id
CROSS JOIN LATERAL (
    SELECT
        CASE
            WHEN u.gender = 'M' AND EXTRACT(DOW FROM o.ordered_at) = 5 AND prod.product_id IN (1, 2) THEN
                2 + (o.order_id % 3)
            WHEN u.gender = 'F' AND prod.product_id = 5 THEN
                1 + (o.order_id % 2)
            ELSE
                1 + (o.order_id % 2)
        END AS quantity
) qty;

UPDATE orders o
SET total_amount = sub.sum_amount
FROM (
    SELECT order_id, COALESCE(SUM(line_amount), 0)::numeric(12, 2) AS sum_amount
    FROM order_items
    GROUP BY order_id
) sub
WHERE o.order_id = sub.order_id;

INSERT INTO stock_transfers (from_store_id, to_store_id, product_id, transfer_qty, status, memo, completed_at)
VALUES
    (4, 1, 1, 50, 'COMPLETED', '물류센터 -> 강남1호점 주류 보충', CURRENT_TIMESTAMP - INTERVAL '3 days'),
    (4, 2, 5, 40, 'COMPLETED', '물류센터 -> 홍대2호점 주기성 상품 보충', CURRENT_TIMESTAMP - INTERVAL '2 days'),
    (1, 3, 9, 15, 'COMPLETED', '강남1호점 -> 성수3호점 간식 이동', CURRENT_TIMESTAMP - INTERVAL '1 day');

INSERT INTO returns (order_item_id, return_qty, reason, return_status)
SELECT
    oi.order_item_id,
    1,
    '단순 변심 반품',
    'APPROVED'
FROM order_items oi
JOIN orders o ON oi.order_id = o.order_id
WHERE o.order_status = 'PARTIAL_RETURNED'
LIMIT 20;

COMMIT;

SELECT 'users' AS tbl, COUNT(*) FROM users
UNION ALL SELECT 'products', COUNT(*) FROM products
UNION ALL SELECT 'store_inventory', COUNT(*) FROM store_inventory
UNION ALL SELECT 'orders', COUNT(*) FROM orders
UNION ALL SELECT 'order_items', COUNT(*) FROM order_items;

ANALYZE;
