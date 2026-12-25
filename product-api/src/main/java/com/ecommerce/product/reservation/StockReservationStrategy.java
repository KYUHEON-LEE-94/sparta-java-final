package com.ecommerce.product.reservation;

/** 재고를 줄이고 예약을 남기는 방법. {@code stock.reservation.strategy} 설정으로 하나만 활성화된다. */
public interface StockReservationStrategy {

    ReservationResult reserve(StockHold hold);

    /** 예약을 취소해 DB 재고를 되돌린 뒤 불린다. */
    default void onReleased(StockHold hold) {
    }
}
