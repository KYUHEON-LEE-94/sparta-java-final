package com.ecommerce.order.service;

import com.ecommerce.order.dto.OrderRequest;
import com.ecommerce.order.dto.OrderResponse;
import com.ecommerce.order.dto.OrderStatus;
import com.ecommerce.order.exception.ServiceException;
import com.ecommerce.order.exception.ServiceExceptionCode;
import com.ecommerce.order.metric.annotation.TimedMetric;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.repository.OrderRepository;
import com.ecommerce.order.reservation.ReservationClaims;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import javax.validation.constraints.NotBlank;

import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import javax.annotation.PostConstruct;
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {
    private final StockClient stockClient;
    private final OrderWriter orderWriter;
    private final ReservationClaims claims;
    private final OrderRepository orderRepository;

    @TimedMetric("order_create")
    public OrderResponse createOrder(OrderRequest request) {
        StockClient.Reservation reservation =
            stockClient.reserve(request.getProductId(), request.getUserId(), request.getQuantity());

        try {
            return buildOrderResponse(orderWriter.save(buildOrder(request, reservation), reservation.getReservationId()));
        } catch (RuntimeException e) {
            giveUp(reservation.getReservationId());
            throw e;
        }
    }

    private void giveUp(Long reservationId) {
        try {
            // 오류가 났어도 저장은 됐을 수 있다. 주문이 없다고 확정한 뒤에만 재고를 되돌린다
            if (claims.abandonUnlessOrdered(reservationId).isEmpty()) {
                stockClient.release(reservationId);
            }
        } catch (RuntimeException e) {
            // 상품 서비스가 오래된 예약을 주기적으로 정리하므로 여기서는 원래 오류를 알리는 것이 먼저다
            log.warn("재고 예약 {}을 바로 되돌리지 못했습니다: {}", reservationId, e.getMessage());
        }
    }

    @TimedMetric("order_get_by_id")
    public OrderResponse getOrderById(Long id) {
        Order order = orderRepository.findById(id)
            .orElseThrow(() -> new ServiceException(ServiceExceptionCode.NOT_FOUND_ORDER));

        return buildOrderResponse(order);
    }

    private Order buildOrder(OrderRequest request, StockClient.Reservation reservation) {
        Order order = new Order();
        order.setUserId(request.getUserId());
        order.setProductId(request.getProductId());
        order.setShoppingAddress(request.getShoppingAddress());
        order.setQuantity(request.getQuantity());
        // 금액과 상태는 요청 값을 믿지 않고 서버가 정한다
        order.setTotalPrice(reservation.getUnitPrice().multiply(BigDecimal.valueOf(request.getQuantity())));
        order.setStatus(OrderStatus.PENDING);
        return order;
    }

    private OrderResponse buildOrderResponse(Order order) {
        return OrderResponse.builder()
            .orderId(order.getId())
            .userId(order.getUserId())
            .productId(order.getProductId())
            .shoppingAddress(order.getShoppingAddress())
            .quantity(order.getQuantity())
            .totalPrice(order.getTotalPrice())
            .status(order.getStatus())
            .createdAt(order.getCreatedAt())
            .build();
    }
}
