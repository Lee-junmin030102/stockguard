package stockguard.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class AnalyticsService {

    private final JdbcTemplate jdbcTemplate;

    public AnalyticsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public List<?> getSalesSummary(LocalDateTime startAt, LocalDateTime endAt) {
        String sql = """
                SELECT s.store_id,
                       s.store_name,
                       c.category_id,
                       c.category_name,
                       DATE_TRUNC('month', o.ordered_at) AS sales_month,
                       COUNT(DISTINCT o.order_id) AS order_count,
                       SUM(oi.quantity) AS total_sold_qty,
                       SUM(oi.line_amount) AS total_sales_amount
                FROM orders o
                JOIN stores s ON o.store_id = s.store_id
                JOIN order_items oi ON o.order_id = oi.order_id
                JOIN products p ON oi.product_id = p.product_id
                JOIN categories c ON p.category_id = c.category_id
                WHERE o.order_status IN ('PAID', 'PARTIAL_RETURNED')
                  AND o.ordered_at >= ?
                  AND o.ordered_at < ?
                GROUP BY s.store_id, s.store_name, c.category_id, c.category_name, DATE_TRUNC('month', o.ordered_at)
                ORDER BY sales_month DESC, total_sales_amount DESC
                """;

        return jdbcTemplate.queryForList(sql, Timestamp.valueOf(startAt), Timestamp.valueOf(endAt));
    }

    @Transactional(readOnly = true)
    public List<?> getPatternReplenishmentRecommendations(Integer targetDayOfWeek, int lookbackDays) {
        String sql = """
                WITH pattern_stats AS (
                    SELECT o.store_id,
                           oi.product_id,
                           u.gender,
                           CAST(EXTRACT(DOW FROM o.ordered_at) AS INTEGER) AS day_of_week,
                           COUNT(*) AS purchase_events,
                           SUM(oi.quantity) AS total_pattern_qty,
                           CEIL(SUM(oi.quantity)::numeric / GREATEST(1.0, ? / 7.0))::integer AS expected_weekly_demand
                    FROM orders o
                    JOIN users u ON o.user_id = u.user_id
                    JOIN order_items oi ON o.order_id = oi.order_id
                    WHERE o.order_status IN ('PAID', 'PARTIAL_RETURNED')
                      AND o.ordered_at >= CURRENT_TIMESTAMP - (? * INTERVAL '1 day')
                      AND (CAST(? AS INTEGER) IS NULL OR CAST(EXTRACT(DOW FROM o.ordered_at) AS INTEGER) = CAST(? AS INTEGER))
                    GROUP BY o.store_id, oi.product_id, u.gender, CAST(EXTRACT(DOW FROM o.ordered_at) AS INTEGER)
                ),
                ranked_patterns AS (
                    SELECT ps.*,
                           ROW_NUMBER() OVER (
                               PARTITION BY ps.store_id, ps.product_id
                               ORDER BY ps.total_pattern_qty DESC, ps.purchase_events DESC
                           ) AS pattern_rank
                    FROM pattern_stats ps
                )
                SELECT rp.store_id,
                       s.store_name,
                       rp.product_id,
                       p.product_name,
                       c.category_name,
                       c.is_periodic,
                       rp.gender AS dominant_gender,
                       rp.day_of_week,
                       rp.purchase_events,
                       rp.total_pattern_qty,
                       rp.expected_weekly_demand,
                       si.stock_qty,
                       si.reserved_qty,
                       (si.stock_qty - si.reserved_qty) AS available_qty,
                       si.safety_stock,
                       GREATEST(
                           0,
                           GREATEST(si.safety_stock, rp.expected_weekly_demand) - (si.stock_qty - si.reserved_qty)
                       ) AS recommended_order_qty
                FROM ranked_patterns rp
                JOIN store_inventory si
                  ON rp.store_id = si.store_id AND rp.product_id = si.product_id
                JOIN stores s ON rp.store_id = s.store_id
                JOIN products p ON rp.product_id = p.product_id
                JOIN categories c ON p.category_id = c.category_id
                WHERE rp.pattern_rank = 1
                  AND (si.stock_qty - si.reserved_qty) < GREATEST(si.safety_stock, rp.expected_weekly_demand)
                ORDER BY recommended_order_qty DESC, rp.total_pattern_qty DESC
                """;

        return jdbcTemplate.queryForList(
                sql,
                lookbackDays,
                lookbackDays,
                targetDayOfWeek,
                targetDayOfWeek
        );
    }

    @Transactional(readOnly = true)
    public List<?> getInventoryStatus(Integer storeId) {
        if (storeId != null) {
            String sql = """
                    SELECT si.store_id,
                           s.store_name,
                           si.product_id,
                           p.product_name,
                           c.category_name,
                           si.stock_qty,
                           si.reserved_qty,
                           (si.stock_qty - si.reserved_qty) AS available_qty,
                           si.updated_at
                    FROM store_inventory si
                    JOIN stores s ON si.store_id = s.store_id
                    JOIN products p ON si.product_id = p.product_id
                    JOIN categories c ON p.category_id = c.category_id
                    WHERE si.store_id = ?
                    ORDER BY si.store_id ASC, si.product_id ASC
                    """;
            return jdbcTemplate.queryForList(sql, storeId);
        }

        String sql = """
                SELECT si.store_id,
                       s.store_name,
                       si.product_id,
                       p.product_name,
                       c.category_name,
                       si.stock_qty,
                       si.reserved_qty,
                       (si.stock_qty - si.reserved_qty) AS available_qty,
                       si.updated_at
                FROM store_inventory si
                JOIN stores s ON si.store_id = s.store_id
                JOIN products p ON si.product_id = p.product_id
                JOIN categories c ON p.category_id = c.category_id
                ORDER BY si.store_id ASC, si.product_id ASC
                """;
        return jdbcTemplate.queryForList(sql);
    }

    @Transactional(readOnly = true)
    public List<?> getStoreMapStatus() {
        String storeSql = """
                SELECT s.store_id,
                       s.store_name,
                       s.region,
                       s.address,
                       s.phone,
                       s.latitude,
                       s.longitude,
                       COUNT(si.product_id) AS total_products,
                       COALESCE(SUM(si.stock_qty - si.reserved_qty), 0) AS total_available_qty,
                       COUNT(*) FILTER (WHERE (si.stock_qty - si.reserved_qty) < si.safety_stock) AS low_stock_count
                FROM stores s
                LEFT JOIN store_inventory si ON s.store_id = si.store_id
                WHERE s.is_active = TRUE
                GROUP BY s.store_id, s.store_name, s.region, s.address, s.phone, s.latitude, s.longitude
                ORDER BY s.store_id ASC
                """;

        String lowStockSql = """
                SELECT si.store_id,
                       si.product_id,
                       p.product_name,
                       c.category_name,
                       si.stock_qty,
                       si.reserved_qty,
                       (si.stock_qty - si.reserved_qty) AS available_qty,
                       si.safety_stock,
                       (si.safety_stock - (si.stock_qty - si.reserved_qty)) AS shortage_qty
                FROM store_inventory si
                JOIN products p ON si.product_id = p.product_id
                JOIN categories c ON p.category_id = c.category_id
                WHERE (si.stock_qty - si.reserved_qty) < si.safety_stock
                ORDER BY si.store_id ASC, shortage_qty DESC, si.product_id ASC
                """;

        var stores = jdbcTemplate.queryForList(storeSql);
        var lowStockRows = jdbcTemplate.queryForList(lowStockSql);

        var lowStockByStore = lowStockRows.stream()
                .collect(Collectors.groupingBy(row -> ((Number) row.get("store_id")).longValue()));

        var result = new ArrayList<>();
        for (var store : stores) {
            var item = new LinkedHashMap<>(store);
            long storeId = ((Number) store.get("store_id")).longValue();
            long lowStockCount = ((Number) store.get("low_stock_count")).longValue();
            item.put("health_status", lowStockCount > 0 ? "WARNING" : "NORMAL");
            item.put("low_stock_items", lowStockByStore.getOrDefault(storeId, List.of()));
            result.add(item);
        }

        return result;
    }

    @Transactional(readOnly = true)
    public List<?> getNearestTransferRecommendations(Long toStoreId, Long productId) {
        String sql = """
                SELECT src.store_id AS from_store_id,
                       src.store_name AS from_store_name,
                       src.region AS from_region,
                       src.latitude AS from_latitude,
                       src.longitude AS from_longitude,
                       dst.store_id AS to_store_id,
                       dst.store_name AS to_store_name,
                       dst.latitude AS to_latitude,
                       dst.longitude AS to_longitude,
                       p.product_id,
                       p.product_name,
                       (src_inv.stock_qty - src_inv.reserved_qty) AS from_available_qty,
                       src_inv.safety_stock AS from_safety_stock,
                       ((src_inv.stock_qty - src_inv.reserved_qty) - src_inv.safety_stock) AS surplus_qty,
                       (dst_inv.stock_qty - dst_inv.reserved_qty) AS to_available_qty,
                       dst_inv.safety_stock AS to_safety_stock,
                       GREATEST(0, dst_inv.safety_stock - (dst_inv.stock_qty - dst_inv.reserved_qty)) AS shortage_qty,
                       LEAST(
                           ((src_inv.stock_qty - src_inv.reserved_qty) - src_inv.safety_stock),
                           GREATEST(1, dst_inv.safety_stock - (dst_inv.stock_qty - dst_inv.reserved_qty))
                       ) AS recommended_transfer_qty,
                       ROUND(
                           (6371.0 * ACOS(
                               LEAST(1.0::double precision, GREATEST(-1.0::double precision,
                                   COS(RADIANS(dst.latitude::double precision))
                                   * COS(RADIANS(src.latitude::double precision))
                                   * COS(RADIANS(src.longitude::double precision) - RADIANS(dst.longitude::double precision))
                                   + SIN(RADIANS(dst.latitude::double precision))
                                   * SIN(RADIANS(src.latitude::double precision))
                               ))
                           ))::numeric,
                           2
                       ) AS distance_km
                FROM stores dst
                JOIN store_inventory dst_inv
                  ON dst.store_id = dst_inv.store_id AND dst_inv.product_id = ?
                JOIN stores src
                  ON src.store_id != dst.store_id AND src.is_active = TRUE
                JOIN store_inventory src_inv
                  ON src.store_id = src_inv.store_id AND src_inv.product_id = ?
                JOIN products p
                  ON p.product_id = ?
                WHERE dst.store_id = ?
                  AND (src_inv.stock_qty - src_inv.reserved_qty) > src_inv.safety_stock
                ORDER BY distance_km ASC, surplus_qty DESC
                """;

        return jdbcTemplate.queryForList(sql, productId, productId, productId, toStoreId);
    }

    @Transactional(readOnly = true)
    public Object getWarehouse3dStatus(Long storeId) {
        long targetStoreId = (storeId != null) ? storeId : 1L;

        String storeSql = """
                SELECT store_id, store_name, region, address, phone
                FROM stores
                WHERE store_id = ?
                """;

        String itemSql = """
                SELECT si.store_id,
                       s.store_name,
                       c.category_id,
                       c.category_name,
                       c.is_periodic,
                       p.product_id,
                       p.product_name,
                       p.unit_price,
                       si.stock_qty,
                       si.reserved_qty,
                       (si.stock_qty - si.reserved_qty) AS available_qty,
                       si.safety_stock,
                       GREATEST(0, si.safety_stock - (si.stock_qty - si.reserved_qty)) AS shortage_qty,
                       CASE
                           WHEN (si.stock_qty - si.reserved_qty) = 0 THEN 'OUT_OF_STOCK'
                           WHEN (si.stock_qty - si.reserved_qty) < si.safety_stock THEN 'LOW'
                           ELSE 'NORMAL'
                       END AS stock_status,
                       si.updated_at
                FROM store_inventory si
                JOIN stores s ON si.store_id = s.store_id
                JOIN products p ON si.product_id = p.product_id
                JOIN categories c ON p.category_id = c.category_id
                WHERE si.store_id = ?
                ORDER BY c.category_id ASC, p.product_id ASC
                """;

        var storeRows = jdbcTemplate.queryForList(storeSql, targetStoreId);
        var items = jdbcTemplate.queryForList(itemSql, targetStoreId);

        long totalStockQty = 0;
        long totalReservedQty = 0;
        long totalAvailableQty = 0;
        long lowStockCount = 0;

        for (var item : items) {
            totalStockQty += ((Number) item.get("stock_qty")).longValue();
            totalReservedQty += ((Number) item.get("reserved_qty")).longValue();
            totalAvailableQty += ((Number) item.get("available_qty")).longValue();
            if (!"NORMAL".equals(item.get("stock_status"))) {
                lowStockCount++;
            }
        }

        var summary = new LinkedHashMap<>();
        summary.put("total_products", items.size());
        summary.put("low_stock_count", lowStockCount);
        summary.put("total_stock_qty", totalStockQty);
        summary.put("total_reserved_qty", totalReservedQty);
        summary.put("total_available_qty", totalAvailableQty);

        var result = new LinkedHashMap<>();
        result.put("store", storeRows.isEmpty() ? null : storeRows.get(0));
        result.put("summary", summary);
        result.put("items", items);
        return result;
    }
}
