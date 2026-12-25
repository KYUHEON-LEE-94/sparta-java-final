package com.ecommerce.product.reservation;

import com.ecommerce.product.model.Product;
import com.ecommerce.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/** 상품 행을 잠그고 읽은 뒤 재고를 줄인다. 품절된 뒤의 요청도 모두 줄을 선다. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "stock.reservation.strategy", havingValue = "pessimistic")
public class PessimisticLockStrategy implements StockReservationStrategy {

    private final ProductRepository products;
    private final ReservationRepository reservations;
    private final TransactionTemplate transaction;

    @Override
    public ReservationResult reserve(StockHold hold) {
        return transaction.execute(tx -> {
            Product product = products.findByIdForUpdate(hold.getProductId()).orElse(null);
            if (product == null) {
                return ReservationResult.rejected(ReservationResult.Code.NOT_FOUND);
            }
            if (product.getStock() < hold.getQuantity()) {
                return ReservationResult.rejected(ReservationResult.Code.SOLD_OUT);
            }
            Optional<Long> id = reservations.insert(hold.getProductId(), hold.getUserId(), hold.getQuantity());
            if (id.isEmpty()) {
                return ReservationResult.rejected(ReservationResult.Code.ALREADY_RESERVED);
            }
            product.setStock(product.getStock() - hold.getQuantity());
            return ReservationResult.reserved(id.get(), product.getPrice());
        });
    }
}
