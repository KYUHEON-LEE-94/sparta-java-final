package com.ecommerce.order.reservation;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class ReservationClaims {

    private static final String INSERT = "INSERT INTO reservation_claim (reservation_id, order_id, created_at) VALUES (?, ?, NOW(6))";

    private final JdbcTemplate jdbc;

    /** 주문을 저장하는 트랜잭션 안에서 부른다. 이미 포기한 예약이면 예외가 나서 주문도 저장되지 않는다. */
    public void order(Long reservationId, Long orderId) {
        jdbc.update(INSERT, reservationId, orderId);
    }

    /**
     * 이 예약으로 된 주문이 없으면 앞으로도 생기지 않게 막는다. 저장 중인 주문이 있으면 끝날 때까지 기다린다.
     *
     * @return 이미 주문이 있으면 주문 번호
     */
    public Optional<Long> abandonUnlessOrdered(Long reservationId) {
        try {
            jdbc.update(INSERT, reservationId, null);
            return Optional.empty();
        } catch (DuplicateKeyException e) {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT order_id FROM reservation_claim WHERE reservation_id = ?", Long.class, reservationId));
        }
    }
}
