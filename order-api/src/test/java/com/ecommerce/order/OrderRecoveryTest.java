package com.ecommerce.order;

import com.ecommerce.order.dto.OrderCreatedEvent;
import com.ecommerce.order.dto.OrderStatus;
import com.ecommerce.order.model.Order;
import com.ecommerce.order.outbox.Outbox;
import com.ecommerce.order.reservation.ReservationClaims;
import com.ecommerce.order.service.OrderWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.concurrent.ListenableFuture;
import org.springframework.util.concurrent.SettableListenableFuture;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 주문·예약 결말·이벤트가 함께 저장되는지, 실패한 전송이 남는지를 실제 MySQL에서 확인한다. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.zipkin.enabled=false", "outbox.poll-interval-ms=3600000"})
class OrderRecoveryTest {

    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("orderdb").withUsername("root").withPassword("rootpassword");
    static final AtomicLong RESERVATION = new AtomicLong();

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
    }

    @MockBean KafkaTemplate<String, OrderCreatedEvent> kafka;
    @Autowired OrderWriter writer;
    @Autowired ReservationClaims claims;
    @Autowired Outbox outbox;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM order_outbox");
        jdbc.update("DELETE FROM `order`");
    }

    @Test
    void keepsTheEventUntilKafkaAcceptsIt() {
        long reservationId = RESERVATION.incrementAndGet();
        Long orderId = writer.save(order(), reservationId).getId();

        when(kafka.send(anyString(), any())).thenReturn(failed());
        outbox.relay();
        assertThat(count("order_outbox")).isEqualTo(1);

        reset(kafka);
        when(kafka.send(anyString(), any())).thenReturn(sent());
        outbox.relay();
        outbox.relay();

        assertThat(count("order_outbox")).isZero();
        verify(kafka, times(1)).send(anyString(), argThat((OrderCreatedEvent e) ->
                e.getOrderId().equals(orderId) && e.getReservationId() == reservationId));
    }

    @Test
    void doesNotSaveAnOrderForAnAbandonedReservation() {
        long reservationId = RESERVATION.incrementAndGet();
        assertThat(claims.abandonUnlessOrdered(reservationId)).isEmpty();
        assertThat(claims.abandonUnlessOrdered(reservationId)).isEmpty();

        assertThatThrownBy(() -> writer.save(order(), reservationId)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(count("`order`")).isZero();
        assertThat(count("order_outbox")).isZero();
    }

    @Test
    void doesNotAbandonAReservationThatHasAnOrder() {
        long reservationId = RESERVATION.incrementAndGet();
        Long orderId = writer.save(order(), reservationId).getId();

        assertThat(claims.abandonUnlessOrdered(reservationId)).contains(orderId);
    }

    @Test
    void orderingAndAbandoningAtTheSameTimeHasExactlyOneWinner() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        int ordered = 0;
        for (int i = 0; i < 100; i++) {
            long reservationId = RESERVATION.incrementAndGet();
            CyclicBarrier together = new CyclicBarrier(2);
            Future<Boolean> save = pool.submit(() -> {
                together.await();
                try {
                    writer.save(order(), reservationId);
                    return true;
                } catch (DataIntegrityViolationException e) {
                    return false;
                }
            });
            Future<Boolean> abandon = pool.submit(() -> {
                together.await();
                return claims.abandonUnlessOrdered(reservationId).isEmpty();
            });
            boolean saved = save.get(10, TimeUnit.SECONDS);
            assertThat(abandon.get(10, TimeUnit.SECONDS)).isEqualTo(!saved);
            ordered += saved ? 1 : 0;
        }
        pool.shutdown();
        assertThat(count("`order`")).isEqualTo(ordered);
    }

    @Test
    void acceptsNewOrdersWhileTheRelayIsWaitingForKafka() throws Exception {
        writer.save(order(), RESERVATION.incrementAndGet());
        SettableListenableFuture<org.springframework.kafka.support.SendResult<String, OrderCreatedEvent>> slow = new SettableListenableFuture<>();
        CountDownLatch sending = new CountDownLatch(1);
        when(kafka.send(anyString(), any())).thenAnswer(i -> {
            sending.countDown();
            return slow;
        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> relay = pool.submit(outbox::relay);
        assertThat(sending.await(5, TimeUnit.SECONDS)).isTrue();

        Future<Order> next = pool.submit(() -> writer.save(order(), RESERVATION.incrementAndGet()));

        assertThat(next.get(3, TimeUnit.SECONDS).getId()).isNotNull();
        slow.set(null);
        relay.get(5, TimeUnit.SECONDS);
        pool.shutdown();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static <T> ListenableFuture<T> sent() {
        SettableListenableFuture<T> f = new SettableListenableFuture<>();
        f.set(null);
        return f;
    }

    private static <T> ListenableFuture<T> failed() {
        SettableListenableFuture<T> f = new SettableListenableFuture<>();
        f.setException(new IllegalStateException("kafka down"));
        return f;
    }

    private static Order order() {
        Order order = new Order();
        order.setUserId("shop");
        order.setProductId(1L);
        order.setShoppingAddress("서울");
        order.setQuantity(1);
        order.setTotalPrice(BigDecimal.TEN);
        order.setStatus(OrderStatus.PENDING);
        return order;
    }
}
