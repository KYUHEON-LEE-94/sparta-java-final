package com.ecommerce.product.reservation;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class ReservationRepository {

    private final JdbcTemplate jdbc;

    /** 재고가 충분할 때만 줄인다. 확인과 차감이 한 문장이라 그 사이에 다른 주문이 끼어들 수 없다. */
    public boolean decreaseStock(Long productId, int quantity) {
        return jdbc.update("UPDATE products SET stock = stock - ?, updated_at = NOW(6) WHERE id = ? AND stock >= ?",
                quantity, productId, quantity) == 1;
    }

    public void increaseStock(Long productId, int quantity) {
        jdbc.update("UPDATE products SET stock = stock + ?, updated_at = NOW(6) WHERE id = ?", quantity, productId);
    }

    public Optional<Integer> findStock(Long productId) {
        return Optional.ofNullable(DataAccessUtils.singleResult(
                jdbc.queryForList("SELECT stock FROM products WHERE id = ?", Integer.class, productId)));
    }

    public BigDecimal findPrice(Long productId) {
        return jdbc.queryForObject("SELECT price FROM products WHERE id = ?", BigDecimal.class, productId);
    }

    /** 이미 예약한 구매자면 빈 값을 돌려준다. */
    public Optional<Long> insert(Long productId, String userId, int quantity) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        try {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO stock_reservation (product_id, user_id, quantity, status, created_at) "
                                + "VALUES (?, ?, ?, 'RESERVED', NOW(6))", Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, productId);
                ps.setString(2, userId);
                ps.setInt(3, quantity);
                return ps;
            }, key);
        } catch (DuplicateKeyException e) {
            return Optional.empty();
        }
        return Optional.of(key.getKey().longValue());
    }

    /** 같은 메시지가 다시 와도 결과가 같다. */
    public boolean confirm(Long reservationId, Long orderId) {
        return jdbc.update("UPDATE stock_reservation SET status = 'CONFIRMED', order_id = ? WHERE id = ?",
                orderId, reservationId) == 1;
    }

    public Optional<StockHold> findUnconfirmedForUpdate(Long reservationId) {
        return jdbc.query("SELECT product_id, user_id, quantity FROM stock_reservation "
                                + "WHERE id = ? AND status = 'RESERVED' FOR UPDATE",
                        (rs, i) -> new StockHold(rs.getLong(1), rs.getString(2), rs.getInt(3)), reservationId)
                .stream().findFirst();
    }

    /** 시각은 DB 기준으로 비교해 서버마다 시계가 달라도 결과가 같다. */
    public List<Long> findUnconfirmedOlderThan(Duration age, int limit) {
        return jdbc.queryForList("SELECT id FROM stock_reservation WHERE status = 'RESERVED' "
                        + "AND created_at < NOW(6) - INTERVAL ? SECOND ORDER BY created_at LIMIT ?",
                Long.class, age.getSeconds(), limit);
    }

    public void delete(Long reservationId) {
        jdbc.update("DELETE FROM stock_reservation WHERE id = ?", reservationId);
    }
}
