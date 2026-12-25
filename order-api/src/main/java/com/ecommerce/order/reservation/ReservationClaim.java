package com.ecommerce.order.reservation;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import javax.persistence.*;
import java.time.LocalDateTime;

/** 재고 예약 하나의 결말. 기본 키가 하나뿐이라 주문과 포기 중 먼저 기록된 쪽만 남는다. */
@Getter
@Entity
@Table(name = "reservation_claim")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReservationClaim {

    @Id
    @Column(name = "reservation_id")
    Long reservationId;

    /** 비어 있으면 주문하지 않고 포기한 예약이다. */
    @Column(name = "order_id")
    Long orderId;

    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
}
