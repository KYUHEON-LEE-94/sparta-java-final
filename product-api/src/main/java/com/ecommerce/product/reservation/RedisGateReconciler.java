package com.ecommerce.product.reservation;

import com.ecommerce.product.service.RedisKeyUtil;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Redis에서 차감한 직후 서버가 죽으면 Redis 재고가 실제보다 작아져 남은 수량을 팔지 못한다.
 * 두 번 연속 작게 보이면 키를 지워 다음 요청이 DB 재고로 다시 채우게 한다.
 * 처리 중인 요청 때문에 잘못 지워도 최종 기준이 DB라 초과 판매로 이어지지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "stock.reservation.strategy", havingValue = "redis", matchIfMissing = true)
public class RedisGateReconciler {

    private final StringRedisTemplate redis;
    private final ReservationRepository reservations;
    private final MeterRegistry meters;
    private Set<Long> suspects = Set.of();

    @Scheduled(fixedDelayString = "${stock.reservation.cleanup-interval-ms}")
    public void reconcile() {
        Set<Long> low = new HashSet<>();
        for (Long productId : loadedProducts()) {
            String gate = redis.opsForValue().get(RedisKeyUtil.getStockKey(productId));
            Optional<Integer> stock = reservations.findStock(productId);
            if (gate == null || stock.isEmpty() || Long.parseLong(gate) >= stock.get()) {
                continue;
            }
            if (suspects.contains(productId)) {
                redis.delete(List.of(RedisKeyUtil.getStockKey(productId), RedisKeyUtil.getBuyersKey(productId)));
                meters.counter("stock_gate_reset").increment();
                log.warn("상품 {}의 Redis 재고({})가 DB({})보다 작아 다시 채웁니다.", productId, gate, stock.get());
            } else {
                low.add(productId);
            }
        }
        suspects = low;
    }

    private List<Long> loadedProducts() {
        return redis.execute((org.springframework.data.redis.core.RedisCallback<List<Long>>) connection -> {
            List<Long> ids = new ArrayList<>();
            try (Cursor<byte[]> keys = connection.scan(ScanOptions.scanOptions().match("stock:*").count(500).build())) {
                keys.forEachRemaining(key -> {
                    String id = new String(key).substring("stock:".length());
                    if (id.chars().allMatch(Character::isDigit)) {
                        ids.add(Long.valueOf(id));
                    }
                });
            }
            return ids;
        });
    }
}
