package stockguard.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import stockguard.dto.CartReserveRequest;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class CartReservationService {

    private final JdbcTemplate jdbcTemplate;

    public CartReservationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public Map<String, Object> reserve(CartReserveRequest request) {
        if (request.getReserveQty() <= 0) {
            throw new IllegalArgumentException("reserveQty must be positive");
        }
        int ttl = (request.getTtlMinutes() > 0) ? request.getTtlMinutes() : 15;

        var rows = jdbcTemplate.queryForList(
                """
                SELECT store_id, product_id, stock_qty, reserved_qty
                FROM store_inventory
                WHERE store_id = ? AND product_id = ?
                FOR UPDATE
                """,
                request.getStoreId(),
                request.getProductId()
        );

        if (rows.isEmpty()) {
            throw new IllegalArgumentException("store_inventory row not found");
        }

        int stockQty = ((Number) rows.get(0).get("stock_qty")).intValue();
        int reservedQty = ((Number) rows.get(0).get("reserved_qty")).intValue();
        int availableQty = stockQty - reservedQty;

        if (availableQty < request.getReserveQty()) {
            throw new IllegalStateException("insufficient available stock: available=" + availableQty);
        }

        jdbcTemplate.update(
                """
                UPDATE store_inventory
                SET reserved_qty = reserved_qty + ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE store_id = ? AND product_id = ?
                """,
                request.getReserveQty(),
                request.getStoreId(),
                request.getProductId()
        );

        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(ttl);
        Long reservationId = jdbcTemplate.queryForObject(
                """
                INSERT INTO cart_reservations (user_id, store_id, product_id, reserved_qty, status, expires_at)
                VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                RETURNING reservation_id
                """,
                Long.class,
                request.getUserId(),
                request.getStoreId(),
                request.getProductId(),
                request.getReserveQty(),
                Timestamp.valueOf(expiresAt)
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reservationId", reservationId);
        result.put("status", "ACTIVE");
        result.put("reservedQty", request.getReserveQty());
        result.put("expiresAt", expiresAt);
        return result;
    }

    @Transactional
    public Map<String, Object> expireReservations() {
        var expiredRows = jdbcTemplate.queryForList(
                """
                UPDATE cart_reservations
                SET status = 'EXPIRED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE status = 'ACTIVE'
                  AND expires_at <= CURRENT_TIMESTAMP
                RETURNING reservation_id, store_id, product_id, reserved_qty
                """
        );

        int releasedCount = 0;
        for (Map<String, Object> row : expiredRows) {
            int storeId = ((Number) row.get("store_id")).intValue();
            int productId = ((Number) row.get("product_id")).intValue();
            int reserveQty = ((Number) row.get("reserved_qty")).intValue();

            jdbcTemplate.update(
                    """
                    UPDATE store_inventory
                    SET reserved_qty = GREATEST(0, reserved_qty - ?),
                        updated_at = CURRENT_TIMESTAMP
                    WHERE store_id = ? AND product_id = ?
                    """,
                    reserveQty,
                    storeId,
                    productId
            );
            releasedCount++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("expiredCount", releasedCount);
        result.put("status", "COMPLETED");
        return result;
    }
}