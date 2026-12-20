package stockguard.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import stockguard.dto.StockTransferRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class StockTransferService {

    private final JdbcTemplate jdbcTemplate;

    public StockTransferService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public Map<String, Object> transfer(StockTransferRequest request) {
        if (request.getTransferQty() <= 0) {
            throw new IllegalArgumentException("transferQty must be positive");
        }
        if (request.getFromStoreId() == request.getToStoreId()) {
            throw new IllegalArgumentException("fromStoreId and toStoreId must be different");
        }

        int firstStoreId = Math.min(request.getFromStoreId(), request.getToStoreId());
        int secondStoreId = Math.max(request.getFromStoreId(), request.getToStoreId());

        var lockedRows = jdbcTemplate.queryForList(
                """
                SELECT store_id, product_id, stock_qty, reserved_qty
                FROM store_inventory
                WHERE product_id = ? AND store_id IN (?, ?)
                ORDER BY store_id ASC
                FOR UPDATE
                """,
                request.getProductId(),
                firstStoreId,
                secondStoreId
        );

        Map<Integer, Map<String, Object>> byStore = new LinkedHashMap<>();
        for (Map<String, Object> row : lockedRows) {
            byStore.put(((Number) row.get("store_id")).intValue(), row);
        }

        Map<String, Object> fromRow = byStore.get(request.getFromStoreId());
        Map<String, Object> toRow = byStore.get(request.getToStoreId());

        if (fromRow == null || toRow == null) {
            throw new IllegalArgumentException("store_inventory row missing for transfer");
        }

        int fromStock = ((Number) fromRow.get("stock_qty")).intValue();
        int fromReserved = ((Number) fromRow.get("reserved_qty")).intValue();
        int fromAvailable = fromStock - fromReserved;

        if (fromAvailable < request.getTransferQty()) {
            throw new IllegalStateException("insufficient available stock in source store: available=" + fromAvailable);
        }

        jdbcTemplate.update(
                """
                UPDATE store_inventory
                SET stock_qty = stock_qty - ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE store_id = ? AND product_id = ?
                """,
                request.getTransferQty(),
                request.getFromStoreId(),
                request.getProductId()
        );

        jdbcTemplate.update(
                """
                UPDATE store_inventory
                SET stock_qty = stock_qty + ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE store_id = ? AND product_id = ?
                """,
                request.getTransferQty(),
                request.getToStoreId(),
                request.getProductId()
        );

        Long transferId = jdbcTemplate.queryForObject(
                """
                INSERT INTO stock_transfers (from_store_id, to_store_id, product_id, transfer_qty, status, memo)
                VALUES (?, ?, ?, ?, 'COMPLETED', ?)
                RETURNING transfer_id
                """,
                Long.class,
                request.getFromStoreId(),
                request.getToStoreId(),
                request.getProductId(),
                request.getTransferQty(),
                request.getMemo()
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transferId", transferId);
        result.put("status", "COMPLETED");
        result.put("transferQty", request.getTransferQty());
        return result;
    }
}