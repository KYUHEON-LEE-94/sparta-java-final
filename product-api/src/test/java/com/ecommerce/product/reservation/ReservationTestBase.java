package com.ecommerce.product.reservation;

import com.ecommerce.product.model.Product;
import com.ecommerce.product.repository.ProductRepository;
import com.ecommerce.product.service.RedisKeyUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import static com.ecommerce.product.reservation.ReservationResult.Code.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** 세 방식이 모두 지켜야 하는 규칙. 방식마다 이 클래스를 상속해 같은 시험을 돌린다. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.zipkin.enabled=false"})
@ActiveProfiles("test")
abstract class ReservationTestBase {

    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("productdb").withUsername("root").withPassword("rootpassword");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

    static {
        MYSQL.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.redis.host", REDIS::getHost);
        registry.add("spring.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @MockBean OrderClient orders;
    @Autowired StaleReservationCleaner cleaner;
    @Autowired ReservationService service;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;

    @Test
    void sellsExactlyTheStockWhenManyBuyersArriveAtOnce() throws Exception {
        Long id = product(50);

        Map<ReservationResult.Code, Long> results = reserveAtOnce(500, i -> new StockHold(id, "shop-" + i, 1));

        assertThat(results).containsOnly(Map.entry(RESERVED, 50L), Map.entry(SOLD_OUT, 450L));
        assertThat(stock(id)).isZero();
        assertThat(reservations(id)).isEqualTo(50);
    }

    @Test
    void sellsOnceToABuyerWhoSendsTheSameOrderManyTimes() throws Exception {
        Long id = product(50);

        Map<ReservationResult.Code, Long> results = reserveAtOnce(100, i -> new StockHold(id, "same-shop", 1));

        assertThat(results).containsOnly(Map.entry(RESERVED, 1L), Map.entry(ALREADY_RESERVED, 99L));
        assertThat(stock(id)).isEqualTo(49);
        assertThat(reservations(id)).isEqualTo(1);
    }

    @Test
    void releaseReturnsTheStockOnceAndLetsTheBuyerTryAgain() {
        Long id = product(1);
        Long reservationId = service.reserve(id, "shop", 1).getReservationId();

        service.release(reservationId);
        service.release(reservationId);

        assertThat(stock(id)).isEqualTo(1);
        assertThat(service.reserve(id, "shop", 1).getCode()).isEqualTo(RESERVED);
        assertThat(service.reserve(id, "other", 1).getCode()).isEqualTo(SOLD_OUT);
    }

    @Test
    void confirmedReservationIsNotReleased() {
        Long id = product(1);
        Long reservationId = service.reserve(id, "shop", 1).getReservationId();
        service.confirm(reservationId, 10L);
        service.confirm(reservationId, 10L);

        service.release(reservationId);

        assertThat(stock(id)).isZero();
        assertThat(reservations(id)).isEqualTo(1);
    }

    @Test
    void rejectsBadQuantityAndUnknownProduct() {
        Long id = product(10);

        assertThat(service.reserve(id, "shop", -5).getCode()).isEqualTo(LIMIT_EXCEEDED);
        assertThat(service.reserve(id, "shop", 2).getCode()).isEqualTo(LIMIT_EXCEEDED);
        assertThat(service.reserve(999_999L, "shop", 1).getCode()).isEqualTo(NOT_FOUND);
        assertThat(stock(id)).isEqualTo(10);
    }

    @Test
    void cleanerConfirmsOrderedReservationsAndReleasesAbandonedOnes() {
        Long id = product(10);
        Long ordered = service.reserve(id, "ordered", 1).getReservationId();
        Long abandoned = service.reserve(id, "abandoned", 1).getReservationId();
        Long recent = service.reserve(id, "recent", 1).getReservationId();
        jdbc.update("UPDATE stock_reservation SET created_at = NOW(6) - INTERVAL 1 HOUR WHERE id IN (?, ?)", ordered, abandoned);
        when(orders.settle(ordered)).thenReturn(Optional.of(77L));
        when(orders.settle(abandoned)).thenReturn(Optional.empty());

        cleaner.clean();

        assertThat(status(ordered)).containsExactly("CONFIRMED");
        assertThat(status(abandoned)).isEmpty();
        assertThat(status(recent)).containsExactly("RESERVED");
        assertThat(stock(id)).isEqualTo(8);
        assertThat(service.reserve(id, "abandoned", 1).getCode()).isEqualTo(RESERVED);
    }

    @Test
    void cleanerKeepsTheReservationWhenOrdersCannotAnswer() {
        Long id = product(1);
        Long reservationId = service.reserve(id, "shop", 1).getReservationId();
        jdbc.update("UPDATE stock_reservation SET created_at = NOW(6) - INTERVAL 1 HOUR WHERE id = ?", reservationId);
        when(orders.settle(reservationId)).thenThrow(new ResourceAccessException("down"));

        cleaner.clean();

        assertThat(status(reservationId)).containsExactly("RESERVED");
        assertThat(stock(id)).isZero();
    }

    @Test
    void confirmingAnUnknownReservationFails() {
        assertThatThrownBy(() -> service.confirm(999_999L, 1L)).isInstanceOf(UnknownReservationException.class);
    }

    List<String> status(Long reservationId) {
        return jdbc.queryForList("SELECT status FROM stock_reservation WHERE id = ?", String.class, reservationId);
    }

    Long product(int stock) {
        return products.save(Product.builder().name("p").description("d").price(BigDecimal.TEN).stock(stock).build()).getId();
    }

    int stock(Long id) {
        return jdbc.queryForObject("SELECT stock FROM products WHERE id = ?", Integer.class, id);
    }

    int reservations(Long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM stock_reservation WHERE product_id = ?", Integer.class, id);
    }

    void loseRedis(Long id) {
        redis.delete(List.of(RedisKeyUtil.getStockKey(id), RedisKeyUtil.getBuyersKey(id)));
    }

    Map<ReservationResult.Code, Long> reserveAtOnce(int count, IntFunction<StockHold> hold) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(64);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ReservationResult.Code>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            StockHold h = hold.apply(i);
            futures.add(pool.submit(() -> {
                start.await();
                return service.reserve(h.getProductId(), h.getUserId(), h.getQuantity()).getCode();
            }));
        }
        Collections.shuffle(futures);
        start.countDown();
        List<ReservationResult.Code> codes = new ArrayList<>();
        for (Future<ReservationResult.Code> f : futures) {
            codes.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return codes.stream().collect(Collectors.groupingBy(c -> c, Collectors.counting()));
    }
}
