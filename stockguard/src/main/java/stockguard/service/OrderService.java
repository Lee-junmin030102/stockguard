package stockguard.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import stockguard.dto.OrderCreateRequest;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class OrderService {

    private final JdbcTemplate jdbcTemplate;

    public OrderService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> createOrder(OrderCreateRequest req) {
        if (req.userId() == null || req.storeId() == null) {
            throw new IllegalArgumentException("사용자 ID와 매장 ID는 필수입니다.");
        }
        if (req.items() == null || req.items().isEmpty()) {
            throw new IllegalArgumentException("주문 상품 목록은 비어 있을 수 없습니다.");
        }

        List<OrderCreateRequest.OrderItemRequest> sortedItems = req.items().stream()
                .sorted((a, b) -> Long.compare(a.productId(), b.productId()))
                .toList();

        BigDecimal totalAmount = BigDecimal.ZERO;
        Map<Long, BigDecimal> unitPriceMap = new HashMap<>();

        for (OrderCreateRequest.OrderItemRequest item : sortedItems) {
            if (item.productId() == null || item.quantity() == null || item.quantity() <= 0) {
                throw new IllegalArgumentException("상품 ID와 주문 수량은 1 이상이어야 합니다.");
            }

            BigDecimal unitPrice = jdbcTemplate.queryForObject("""
                    SELECT unit_price
                    FROM products
                    WHERE product_id = ? AND is_active = TRUE
                    """, BigDecimal.class, item.productId());

            if (unitPrice == null) {
                throw new IllegalStateException("유효하지 않은 상품입니다: " + item.productId());
            }

            int updatedStock = jdbcTemplate.update("""
                    UPDATE store_inventory
                    SET stock_qty = stock_qty - ?,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE store_id = ?
                      AND product_id = ?
                      AND stock_qty >= ?
                    """, item.quantity(), req.storeId(), item.productId(), item.quantity());

            if (updatedStock != 1) {
                throw new IllegalStateException("재고가 부족합니다. productId=" + item.productId());
            }

            BigDecimal lineAmount = unitPrice.multiply(BigDecimal.valueOf(item.quantity()));
            unitPriceMap.put(item.productId(), unitPrice);
            totalAmount = totalAmount.add(lineAmount);
        }

        Long orderId = jdbcTemplate.queryForObject("""
                INSERT INTO orders (user_id, store_id, total_amount, order_status)
                VALUES (?, ?, ?, 'PAID')
                RETURNING order_id
                """, Long.class, req.userId(), req.storeId(), totalAmount);

        for (OrderCreateRequest.OrderItemRequest item : sortedItems) {
            BigDecimal unitPrice = unitPriceMap.get(item.productId());
            BigDecimal lineAmount = unitPrice.multiply(BigDecimal.valueOf(item.quantity()));

            jdbcTemplate.update("""
                    INSERT INTO order_items (order_id, product_id, quantity, unit_price, line_amount)
                    VALUES (?, ?, ?, ?, ?)
                    """, orderId, item.productId(), item.quantity(), unitPrice, lineAmount);

            jdbcTemplate.update("""
                    UPDATE store_inventory
                    SET reserved_qty = GREATEST(0, reserved_qty - ?),
                        updated_at = CURRENT_TIMESTAMP
                    WHERE store_id = ? AND product_id = ?
                    """, item.quantity(), req.storeId(), item.productId());
        }

        if (req.reservationId() != null) {
            int updatedReservation = jdbcTemplate.update("""
                    UPDATE cart_reservations
                    SET status = 'ORDERED',
                        updated_at = CURRENT_TIMESTAMP
                    WHERE reservation_id = ?
                      AND user_id = ?
                      AND status = 'ACTIVE'
                      AND expires_at >= CURRENT_TIMESTAMP
                    """, req.reservationId(), req.userId());

            if (updatedReservation != 1) {
                throw new IllegalStateException("유효하지 않거나 만료된 장바구니 예약입니다.");
            }
        }

        return Map.of(
                "orderId", orderId,
                "status", "PAID",
                "totalAmount", totalAmount
        );
    }
}