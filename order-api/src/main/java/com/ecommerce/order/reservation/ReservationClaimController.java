package com.ecommerce.order.reservation;

import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.Map;

/** 상품 서비스만 부르는 API. 게이트웨이가 공개하는 /order 아래에 두지 않는다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/reservations")
public class ReservationClaimController {

    private final ReservationClaims claims;

    @PostMapping("/{reservationId}/settle")
    @Operation(summary = "오래된 예약의 결말 확정", description = "주문이 있으면 주문 번호를, 없으면 포기로 확정하고 null을 돌려준다.")
    public Map<String, Long> settle(@PathVariable Long reservationId) {
        return Collections.singletonMap("orderId", claims.abandonUnlessOrdered(reservationId).orElse(null));
    }
}
