package com.ecommerce.product.reservation;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 조건부 UPDATE 한 문장으로 재고를 확인하면서 줄인다. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "stock.reservation.strategy", havingValue = "conditional")
public class ConditionalUpdateStrategy implements StockReservationStrategy {

    private final DatabaseReservation database;

    @Override
    public ReservationResult reserve(StockHold hold) {
        return database.reserve(hold);
    }
}
