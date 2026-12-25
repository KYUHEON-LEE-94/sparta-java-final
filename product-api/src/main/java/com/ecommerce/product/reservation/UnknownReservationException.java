package com.ecommerce.product.reservation;

/** 다시 시도해도 성공할 수 없으므로 바로 DLT로 보낸다. */
public class UnknownReservationException extends RuntimeException {

    public UnknownReservationException(Long reservationId, Long orderId) {
        super("주문 " + orderId + "의 예약 " + reservationId + "을 찾을 수 없습니다.");
    }
}
