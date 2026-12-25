package com.ecommerce.product.reservation;

import com.ecommerce.product.service.RedisKeyUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Redis에서 품절과 중복을 먼저 걸러 DB에는 살 수 있는 요청만 보낸다.
 * 최종 기준은 DB다. Redis 값이 사라지거나 실제보다 커도 조건부 UPDATE와 유니크 제약이 초과 판매를 막는다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "stock.reservation.strategy", havingValue = "redis", matchIfMissing = true)
public class RedisGateStrategy implements StockReservationStrategy {

    private static final long PASS = 1, SOLD_OUT = 0, ALREADY_RESERVED = -1, NOT_LOADED = -2;

    /** 확인과 차감을 한 번에 실행해야 동시에 온 요청이 같은 재고를 보지 않는다. */
    private static final RedisScript<Long> ENTER = new DefaultRedisScript<>(
            "local stock = redis.call('GET', KEYS[1]) "
                    + "if not stock then return -2 end "
                    + "if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return -1 end "
                    + "if tonumber(stock) < tonumber(ARGV[2]) then return 0 end "
                    + "redis.call('DECRBY', KEYS[1], ARGV[2]) "
                    + "redis.call('SADD', KEYS[2], ARGV[1]) "
                    + "return 1", Long.class);

    /** 키가 이미 사라졌으면 되돌리지 않는다. 다음 요청이 DB 재고로 다시 채운다. */
    private static final RedisScript<Long> GIVE_BACK = new DefaultRedisScript<>(
            "if redis.call('EXISTS', KEYS[1]) == 1 then redis.call('INCRBY', KEYS[1], ARGV[2]) end "
                    + "if ARGV[3] == '1' then redis.call('SREM', KEYS[2], ARGV[1]) end "
                    + "return 1", Long.class);

    private final StringRedisTemplate redis;
    private final ReservationRepository reservations;
    private final DatabaseReservation database;

    @Override
    public ReservationResult reserve(StockHold hold) {
        long gate = enter(hold);
        if (gate == NOT_LOADED) {
            Optional<Integer> stock = reservations.findStock(hold.getProductId());
            if (stock.isEmpty()) {
                return ReservationResult.rejected(ReservationResult.Code.NOT_FOUND);
            }
            redis.opsForValue().setIfAbsent(RedisKeyUtil.getStockKey(hold.getProductId()), stock.get().toString());
            gate = enter(hold);
        }
        if (gate == ALREADY_RESERVED) {
            return ReservationResult.rejected(ReservationResult.Code.ALREADY_RESERVED);
        }
        if (gate != PASS) {
            return ReservationResult.rejected(ReservationResult.Code.SOLD_OUT);
        }

        ReservationResult result;
        try {
            result = database.reserve(hold);
        } catch (RuntimeException e) {
            giveBack(hold, true);
            throw e;
        }
        if (result.getCode() == ReservationResult.Code.ALREADY_RESERVED) {
            giveBack(hold, false); // 실제로 산 구매자이므로 구매자 목록에는 남긴다
        }
        return result;
    }

    @Override
    public void onReleased(StockHold hold) {
        giveBack(hold, true);
    }

    private long enter(StockHold hold) {
        Long result = redis.execute(ENTER, keys(hold), hold.getUserId(), String.valueOf(hold.getQuantity()));
        return result == null ? SOLD_OUT : result;
    }

    private void giveBack(StockHold hold, boolean removeBuyer) {
        redis.execute(GIVE_BACK, keys(hold), hold.getUserId(), String.valueOf(hold.getQuantity()), removeBuyer ? "1" : "0");
    }

    private List<String> keys(StockHold hold) {
        return List.of(RedisKeyUtil.getStockKey(hold.getProductId()), RedisKeyUtil.getBuyersKey(hold.getProductId()));
    }
}
