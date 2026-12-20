package stockguard.controller;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import stockguard.service.AnalyticsService;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/sales")
    public ResponseEntity<?> salesSummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startAt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endAt
    ) {
        LocalDateTime effectiveStart = (startAt != null) ? startAt : LocalDateTime.now().minusMonths(3);
        LocalDateTime effectiveEnd = (endAt != null) ? endAt : LocalDateTime.now().plusDays(1);
        return ResponseEntity.ok(analyticsService.getSalesSummary(effectiveStart, effectiveEnd));
    }

    @GetMapping("/replenishment")
    public ResponseEntity<?> replenishment(
            @RequestParam(required = false) Integer dayOfWeek,
            @RequestParam(defaultValue = "90") int lookbackDays
    ) {
        return ResponseEntity.ok(analyticsService.getPatternReplenishmentRecommendations(dayOfWeek, lookbackDays));
    }

    @GetMapping("/inventory")
    public ResponseEntity<?> inventory(@RequestParam(required = false) Integer storeId) {
        return ResponseEntity.ok(analyticsService.getInventoryStatus(storeId));
    }

    @GetMapping("/map-status")
    public ResponseEntity<?> mapStatus() {
        return ResponseEntity.ok(analyticsService.getStoreMapStatus());
    }

    @GetMapping("/nearest-transfer")
    public ResponseEntity<?> nearestTransfer(
            @RequestParam Long toStoreId,
            @RequestParam Long productId
    ) {
        return ResponseEntity.ok(analyticsService.getNearestTransferRecommendations(toStoreId, productId));
    }

    @GetMapping("/warehouse-3d")
    public ResponseEntity<?> warehouse3d(@RequestParam(defaultValue = "1") Long storeId) {
        return ResponseEntity.ok(analyticsService.getWarehouse3dStatus(storeId));
    }
}
