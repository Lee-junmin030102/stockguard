package stockguard.dto;

import java.util.List;

public record OrderCreateRequest(
        Long userId,
        Long storeId,
        Long reservationId,
        List<OrderItemRequest> items
) {
    public record OrderItemRequest(
            Long productId,
            Integer quantity
    ) {}
}