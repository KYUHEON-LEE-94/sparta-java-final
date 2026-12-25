package com.ecommerce.product.reservation;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import javax.persistence.*;
import java.time.LocalDateTime;

/** 한 구매자가 한 상품에 대해 잡아 둔 재고. 유니크 제약이 중복 구매를 막는 마지막 기준이다. */
@Getter
@Entity
@Table(name = "stock_reservation",
        indexes = @Index(name = "ix_reservation_status_created", columnList = "status, created_at"),
        uniqueConstraints = @UniqueConstraint(name = "uk_reservation_product_user", columnNames = {"product_id", "user_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class StockReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(name = "product_id", nullable = false)
    Long productId;

    @Column(name = "user_id", nullable = false, length = 100)
    String userId;

    @Column(nullable = false)
    Integer quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    ReservationStatus status;

    @Column(name = "order_id")
    Long orderId;

    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
}
