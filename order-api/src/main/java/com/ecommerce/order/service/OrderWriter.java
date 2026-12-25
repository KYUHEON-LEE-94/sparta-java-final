package com.ecommerce.order.service;

import com.ecommerce.order.dto.OrderCreatedEvent;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.outbox.Outbox;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.reservation.ReservationClaims;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class OrderWriter {

    private final OrderRepository orders;
    private final ReservationClaims claims;
    private final Outbox outbox;

    /** 주문, 예약의 결말, 보낼 이벤트가 함께 저장되거나 함께 취소된다. */
    @Transactional
    public Order save(Order order, Long reservationId) {
        Order saved = orders.save(order);
        claims.order(reservationId, saved.getId());
        outbox.add(OrderCreatedEvent.builder()
                .orderId(saved.getId())
                .userId(saved.getUserId())
                .productId(saved.getProductId())
                .reservationId(reservationId)
                .quantity(saved.getQuantity())
                .build());
        return saved;
    }
}
