package com.ecommerce.product.reservation;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

@Slf4j
@Service
public class ReservationService {

    private final StockReservationStrategy strategy;
    private final ReservationRepository reservations;
    private final TransactionTemplate transaction;
    private final MeterRegistry meters;
    private final int maxQuantity;

    public ReservationService(StockReservationStrategy strategy, ReservationRepository reservations,
                              TransactionTemplate transaction, MeterRegistry meters,
                              @Value("${stock.reservation.max-quantity:1}") int maxQuantity) {
        this.strategy = strategy;
        this.reservations = reservations;
        this.transaction = transaction;
        this.meters = meters;
        this.maxQuantity = maxQuantity;
        log.info("재고 예약 방식: {}", strategy.getClass().getSimpleName());
    }

    public ReservationResult reserve(Long productId, String userId, int quantity) {
        ReservationResult result = quantity < 1 || quantity > maxQuantity
                ? ReservationResult.rejected(ReservationResult.Code.LIMIT_EXCEEDED)
                : strategy.reserve(new StockHold(productId, userId, quantity));
        meters.counter("stock_reservation", "result", result.getCode().name()).increment();
        return result;
    }

    public void confirm(Long reservationId, Long orderId) {
        if (reservations.confirm(reservationId, orderId)) {
            meters.counter("stock_reservation_confirmed").increment();
        } else {
            throw new UnknownReservationException(reservationId, orderId);
        }
    }

    /** 주문을 저장하지 못했을 때 재고를 되돌린다. 이미 확정됐거나 없는 예약이면 아무것도 하지 않는다. */
    public void release(Long reservationId) {
        Optional<StockHold> released = transaction.execute(tx -> {
            Optional<StockHold> hold = reservations.findUnconfirmedForUpdate(reservationId);
            hold.ifPresent(h -> {
                reservations.delete(reservationId);
                reservations.increaseStock(h.getProductId(), h.getQuantity());
            });
            return hold;
        });
        released.ifPresent(hold -> {
            strategy.onReleased(hold);
            meters.counter("stock_reservation_released").increment();
        });
    }
}
