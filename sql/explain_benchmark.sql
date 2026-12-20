EXPLAIN (ANALYZE, BUFFERS)
SELECT o.order_id, o.ordered_at, o.order_status, o.total_amount,
       p.product_name, oi.quantity, oi.line_amount
FROM orders o
JOIN order_items oi ON o.order_id = oi.order_id
JOIN products p ON oi.product_id = p.product_id
WHERE o.user_id = 10
  AND o.order_status = 'PAID'
  AND o.ordered_at >= CURRENT_TIMESTAMP - INTERVAL '90 days'
ORDER BY o.ordered_at DESC
LIMIT 20 OFFSET 0;