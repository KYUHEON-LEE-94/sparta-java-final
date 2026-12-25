package com.ecommerce.product.reservation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class DatabaseReservation {

    private final ReservationRepository reservations;
    private final TransactionTemplate transaction;

    public ReservationResult reserve(StockHold hold) {
        return transaction.execute(tx -> {
            if (!reservations.decreaseStock(hold.getProductId(), hold.getQuantity())) {
                return ReservationResult.rejected(reservations.findStock(hold.getProductId()).isPresent()
                        ? ReservationResult.Code.SOLD_OUT : ReservationResult.Code.NOT_FOUND);
            }
            Optional<Long> id = reservations.insert(hold.getProductId(), hold.getUserId(), hold.getQuantity());
            if (id.isEmpty()) {
                tx.setRollbackOnly(); // 방금 줄인 재고를 되돌린다
                return ReservationResult.rejected(ReservationResult.Code.ALREADY_RESERVED);
            }
            return ReservationResult.reserved(id.get(), reservations.findPrice(hold.getProductId()));
        });
    }
}
