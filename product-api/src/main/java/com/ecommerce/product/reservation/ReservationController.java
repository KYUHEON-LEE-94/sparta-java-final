package com.ecommerce.product.reservation;

import io.swagger.v3.oas.annotations.Operation;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/** 주문 서비스만 부르는 API. 게이트웨이가 공개하는 /product 아래에 두지 않는다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal")
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping("/products/{productId}/reservations")
    @Operation(summary = "재고 예약")
    public ResponseEntity<ReservationResult> reserve(@PathVariable Long productId, @Valid @RequestBody Request request) {
        ReservationResult result = reservationService.reserve(productId, request.getUserId(), request.getQuantity());
        switch (result.getCode()) {
            case RESERVED:
                return ResponseEntity.status(HttpStatus.CREATED).body(result);
            case NOT_FOUND:
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(result);
            default:
                return ResponseEntity.status(HttpStatus.CONFLICT).body(result);
        }
    }

    @DeleteMapping("/reservations/{reservationId}")
    @Operation(summary = "재고 예약 취소")
    public ResponseEntity<Void> release(@PathVariable Long reservationId) {
        reservationService.release(reservationId);
        return ResponseEntity.noContent().build();
    }

    @Getter
    @Setter
    public static class Request {
        @NotBlank
        @Size(max = 100)
        private String userId;
        @NotNull
        private Integer quantity;
    }
}
