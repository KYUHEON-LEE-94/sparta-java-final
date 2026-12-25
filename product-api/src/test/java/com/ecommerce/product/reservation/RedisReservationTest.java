package com.ecommerce.product.reservation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;

import static com.ecommerce.product.reservation.ReservationResult.Code.*;
import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "stock.reservation.strategy=redis")
class RedisReservationTest extends ReservationTestBase {

    @Autowired RedisGateReconciler reconciler;

    @Test
    void doesNotOversellWhenRedisShowsMoreStockThanTheDatabase() throws Exception {
        Long id = product(10);
        redis.opsForValue().set("stock:" + id, "1000");

        Map<ReservationResult.Code, Long> results = reserveAtOnce(200, i -> new StockHold(id, "shop-" + i, 1));

        assertThat(results).containsOnly(Map.entry(RESERVED, 10L), Map.entry(SOLD_OUT, 190L));
        assertThat(stock(id)).isZero();
    }

    @Test
    void remembersBuyersAfterRedisLosesItsData() {
        Long id = product(2);
        service.reserve(id, "shop", 1);
        loseRedis(id);

        assertThat(service.reserve(id, "shop", 1).getCode()).isEqualTo(ALREADY_RESERVED);
        // 중복 요청이 Redis 재고를 축내면 마지막 한 대를 팔지 못한다
        assertThat(service.reserve(id, "other", 1).getCode()).isEqualTo(RESERVED);
        assertThat(service.reserve(id, "third", 1).getCode()).isEqualTo(SOLD_OUT);
    }

    @Test
    void sellsTheRestAfterACrashLeavesRedisTooLow() {
        Long id = product(2);
        // 상품 서버가 Redis에서 차감한 뒤 DB에 쓰기 전에 죽은 상태
        redis.opsForValue().set("stock:" + id, "1");
        redis.opsForSet().add("stock:" + id + ":buyers", "crashed");
        assertThat(service.reserve(id, "crashed", 1).getCode()).isEqualTo(ALREADY_RESERVED);

        reconciler.reconcile();
        assertThat(redis.opsForValue().get("stock:" + id)).isEqualTo("1"); // 한 번만 보고 지우지 않는다
        reconciler.reconcile();

        assertThat(service.reserve(id, "crashed", 1).getCode()).isEqualTo(RESERVED);
        assertThat(service.reserve(id, "other", 1).getCode()).isEqualTo(RESERVED);
        assertThat(service.reserve(id, "third", 1).getCode()).isEqualTo(SOLD_OUT);
    }
}
