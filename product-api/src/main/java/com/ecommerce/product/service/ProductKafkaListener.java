package com.ecommerce.product.service;

import com.ecommerce.product.reservation.ReservationService;
import com.ecommerce.product.dto.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProductKafkaListener {

  private final ReservationService reservationService;

  @KafkaListener(
          topics = "order-created",
          groupId = "product-group",
          containerFactory = "kafkaListenerContainerFactory"
  )
  public void handleOrderCreated(OrderCreatedEvent event) {
    // 실패하면 예외를 그대로 던져 재시도와 DLT로 넘긴다 (KafkaConsumerConfig)
    reservationService.confirm(event.getReservationId(), event.getOrderId());
  }
}
