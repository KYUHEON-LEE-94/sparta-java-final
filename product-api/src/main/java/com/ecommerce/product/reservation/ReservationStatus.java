package com.ecommerce.product.reservation;

public enum ReservationStatus {
    /** 재고는 줄었고 주문 저장을 기다리는 상태 */
    RESERVED,
    /** 주문이 저장된 것을 확인한 상태 */
    CONFIRMED
}
