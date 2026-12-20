package stockguard.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import stockguard.dto.ReturnCreateRequest;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class ReturnService {

    private final JdbcTemplate jdbcTemplate;

    public ReturnService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public Map<String, Object> createReturn(ReturnCreateRequest request) {
        if (request.getReturnQty() <= 0) {
            throw new IllegalArgumentException("returnQty must be positive");
        }

        var items = jdbcTemplate.queryForList(
                """
                SELECT oi.order_item_id,
                       oi.order_id,
                       oi.product_id,
                       oi.quantity,
                       oi.unit_price,
                       o.store_id,
                       o.order_status
                FROM order_items oi
                JOIN orders o ON oi.order_id = o.order_id
                WHERE oi.order_item_id = ?
                FOR UPDATE OF oi
                """,
                request.getOrderItemId()
        );

        if (items.isEmpty()) {
            throw new IllegalArgumentException("order_item not found: " + request.getOrderItemId());
        }

        Map<String, Object> item = items.get(0);
        long orderId = ((Number) item.get("order_id")).longValue();
        int storeId = ((Number) item.get("store_id")).intValue();
        int productId = ((Number) item.get("product_id")).intValue();
        int orderedQty = ((Number) item.get("quantity")).intValue();
        BigDecimal unitPrice = new BigDecimal(item.get("unit_price").toString());

        Long alreadyReturnedObj = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(return_qty), 0)
                FROM returns
                WHERE order_item_id = ?
                  AND return_status <> 'REJECTED'
                """,
                Long.class,
                request.getOrderItemId()
        );
        int alreadyReturnedQty = (alreadyReturnedObj != null) ? alreadyReturnedObj.intValue() : 0;

        int returnableQty = orderedQty - alreadyReturnedQty;
        if (request.getReturnQty() > returnableQty) {
            throw new IllegalStateException("exceeds returnable quantity: returnable=" + returnableQty);
        }

        BigDecimal refundAmount = unitPrice.multiply(BigDecimal.valueOf(request.getReturnQty()));

        Long returnId = jdbcTemplate.queryForObject(
                """
                INSERT INTO returns (order_item_id, return_qty, reason, return_status, processed_at)
                VALUES (?, ?, ?, 'APPROVED', CURRENT_TIMESTAMP)
                RETURNING return_id
                """,
                Long.class,
                request.getOrderItemId(),
                request.getReturnQty(),
                request.getReason()
        );

        jdbcTemplate.update(
                """
                UPDATE store_inventory
                SET stock_qty = stock_qty + ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE store_id = ? AND product_id = ?
                """,
                request.getReturnQty(),
                storeId,
                productId
        );

        jdbcTemplate.update(
                """
                UPDATE orders o
                SET order_status = CASE
                        WHEN NOT EXISTS (
                            SELECT 1
                            FROM order_items oi
                            LEFT JOIN (
                                SELECT order_item_id, COALESCE(SUM(return_qty), 0) AS total_returned
                                FROM returns
                                WHERE return_status <> 'REJECTED'
                                GROUP BY order_item_id
                            ) r ON oi.order_item_id = r.order_item_id
                            WHERE oi.order_id = o.order_id
                              AND COALESCE(r.total_returned, 0) < oi.quantity
                        ) THEN 'RETURNED'
                        ELSE 'PARTIAL_RETURNED'
                    END
                WHERE o.order_id = ?
                """,
                orderId
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("returnId", returnId);
        result.put("orderId", orderId);
        result.put("status", "APPROVED");
        result.put("refundAmount", refundAmount);
        return result;
    }
}