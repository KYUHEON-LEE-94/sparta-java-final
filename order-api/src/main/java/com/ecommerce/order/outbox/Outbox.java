package com.ecommerce.order.outbox;

import com.ecommerce.order.dto.OrderCreatedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.concurrent.ListenableFuture;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * 주문 이벤트를 DB에 먼저 남기고 따로 보낸다. Kafka가 꺼져 있거나 서버가 죽어도 이벤트가 사라지지 않는다.
 * 보낸 뒤 지우기 전에 죽으면 같은 이벤트가 다시 나갈 수 있으므로, 받는 쪽은 중복을 견뎌야 한다.
 */
@Slf4j
@Component
public class Outbox {

    static final String TOPIC = "order-created";
    private static final int BATCH = 500;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final KafkaTemplate<String, OrderCreatedEvent> kafka;
    private final TransactionTemplate transaction;

    public Outbox(JdbcTemplate jdbc, ObjectMapper json, KafkaTemplate<String, OrderCreatedEvent> kafka,
                  PlatformTransactionManager transactionManager, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.json = json;
        this.kafka = kafka;
        this.transaction = new TransactionTemplate(transactionManager);
        // 기본 격리 수준에서는 아래 FOR UPDATE가 테이블 끝까지 잠가, Kafka를 기다리는 동안 새 주문이 저장되지 않는다
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Gauge.builder("order_outbox_pending", this, Outbox::pending).register(meters);
    }

    /** 반드시 주문을 저장하는 트랜잭션 안에서 부른다. */
    public void add(OrderCreatedEvent event) {
        try {
            jdbc.update("INSERT INTO order_outbox (payload, created_at) VALUES (?, NOW(6))", json.writeValueAsString(event));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("주문 이벤트를 저장할 수 없습니다.", e);
        }
    }

    @Scheduled(fixedDelayString = "${outbox.poll-interval-ms:200}")
    public void relay() {
        while (Boolean.TRUE.equals(transaction.execute(tx -> relayBatch()))) {
            // 밀린 이벤트가 남아 있으면 이어서 보낸다
        }
    }

    /** @return 한 묶음을 모두 보냈고 더 남았을 수 있으면 true */
    private boolean relayBatch() {
        // SKIP LOCKED: 주문 서버가 여러 대여도 서로 다른 이벤트를 가져간다
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, payload FROM order_outbox ORDER BY id LIMIT " + BATCH + " FOR UPDATE SKIP LOCKED");
        Map<Object, ListenableFuture<?>> sending = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            ListenableFuture<?> future = kafka.send(TOPIC, read((String) row.get("payload")));
            sending.put(row.get("id"), future);
            if (future.isDone() && error(future) != null) {
                break; // Kafka에 닿지 않으면 한 건마다 기다리지 않고 다음 차례에 다시 시도한다
            }
        }
        int sent = 0;
        Throwable failure = null;
        for (Map.Entry<Object, ListenableFuture<?>> entry : sending.entrySet()) {
            Throwable error = error(entry.getValue());
            if (error == null) {
                jdbc.update("DELETE FROM order_outbox WHERE id = ?", entry.getKey());
                sent++;
            } else {
                failure = error;
            }
        }
        if (failure != null) {
            log.warn("주문 이벤트를 보내지 못해 다시 시도합니다: {}", failure.getMessage());
        }
        return sent == BATCH;
    }

    private Throwable error(ListenableFuture<?> future) {
        try {
            future.get();
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return e;
        }
    }

    private OrderCreatedEvent read(String payload) {
        try {
            return json.readValue(payload, OrderCreatedEvent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 주문 이벤트를 읽을 수 없습니다.", e);
        }
    }

    private double pending() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM order_outbox", Integer.class);
        return count == null ? 0 : count;
    }
}
