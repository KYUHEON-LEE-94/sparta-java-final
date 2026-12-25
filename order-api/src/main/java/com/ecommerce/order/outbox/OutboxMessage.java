package com.ecommerce.order.outbox;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import javax.persistence.*;
import java.time.LocalDateTime;

/** 아직 Kafka로 보내지 않은 이벤트. 주문과 같은 트랜잭션에서 저장하고, 보낸 것이 확인되면 지운다. */
@Getter
@Entity
@Table(name = "order_outbox")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class OutboxMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(nullable = false, length = 2000)
    String payload;

    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
}
