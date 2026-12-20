package stockguard.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import stockguard.dto.CartReserveRequest;
import stockguard.service.CartReservationService;

import java.util.Map;

@RestController
@RequestMapping("/api/cart-reservations")
public class CartReservationController {

    private final CartReservationService cartReservationService;

    public CartReservationController(CartReservationService cartReservationService) {
        this.cartReservationService = cartReservationService;
    }

    @PostMapping
    public ResponseEntity reserve(@RequestBody CartReserveRequest request) {
        return ResponseEntity.ok(cartReservationService.reserve(request));
    }

    @PostMapping("/expire")
    public ResponseEntity expireNow() {
        return ResponseEntity.ok(cartReservationService.expireReservations());
    }
}