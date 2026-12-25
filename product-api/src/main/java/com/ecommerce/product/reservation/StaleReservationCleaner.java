package com.ecommerce.product.reservation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * 오래 확정되지 않은 예약을 정리한다. 주문이 있으면 확정하고, 없으면 재고를 되돌린다.
 * 확정 메시지가 사라졌거나 예약 직후 주문 서버가 죽은 경우를 여기서 복구한다. 여러 서버가 같이 돌아도 결과는 같다.
 */
@Slf4j
@Component
public class StaleReservationCleaner {

    private static final int BATCH = 500;

    private final ReservationRepository reservations;
    private final ReservationService service;
    private final OrderClient orders;
    private final Duration staleAfter;

    public StaleReservationCleaner(ReservationRepository reservations, ReservationService service, OrderClient orders,
                                   @Value("${stock.reservation.stale-after}") Duration staleAfter) {
        this.reservations = reservations;
        this.service = service;
        this.orders = orders;
        this.staleAfter = staleAfter;
    }

    @Scheduled(fixedDelayString = "${stock.reservation.cleanup-interval-ms}")
    public void clean() {
        List<Long> stale = reservations.findUnconfirmedOlderThan(staleAfter, BATCH);
        int confirmed = 0, released = 0;
        for (Long id : stale) {
            try {
                Optional<Long> orderId = orders.settle(id);
                if (orderId.isPresent()) {
                    service.confirm(id, orderId.get());
                    confirmed++;
                } else {
                    service.release(id);
                    released++;
                }
            } catch (UnknownReservationException e) {
                log.info("다른 서버가 먼저 정리한 예약입니다: {}", id);
            } catch (RuntimeException e) {
                log.warn("오래된 예약 정리를 멈추고 다음에 다시 합니다: {}", e.getMessage());
                break;
            }
        }
        if (!stale.isEmpty()) {
            log.info("오래된 예약 {}건 중 {}건 확정, {}건 취소", stale.size(), confirmed, released);
        }
    }
}
