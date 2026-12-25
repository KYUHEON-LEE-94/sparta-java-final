package com.ecommerce.product.config;

import com.ecommerce.product.dto.OrderCreatedEvent;
import com.ecommerce.product.reservation.UnknownReservationException;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.Map;

@Configuration
@Profile("!test")
public class KafkaConsumerConfig {

    public static final String DEAD_LETTER_TOPIC = "order-created.DLT";

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Bean
    public ConsumerFactory<String, OrderCreatedEvent> consumerFactory() {
        JsonDeserializer<OrderCreatedEvent> json = new JsonDeserializer<>(OrderCreatedEvent.class, false);
        return new DefaultKafkaConsumerFactory<>(
                Map.of(
                        ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ConsumerConfig.GROUP_ID_CONFIG, "product-group",
                        // 읽은 위치 기록이 없으면 처음부터 읽는다. 기본값(latest)은 그동안 쌓인 메시지를 건너뛴다
                        ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"
                ),
                new StringDeserializer(),
                // 읽을 수 없는 메시지를 오류로 넘겨받는다. 감싸지 않으면 같은 메시지에서 영원히 멈춘다
                new ErrorHandlingDeserializer<>(json)
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, OrderCreatedEvent> kafkaListenerContainerFactory(
            DefaultErrorHandler orderErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, OrderCreatedEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory());
        factory.setCommonErrorHandler(orderErrorHandler);
        return factory;
    }

    /** 1, 2, 4, 8, 10, 10초 간격으로 다시 시도하고, 그래도 안 되면 DLT에 보관하고 다음 메시지로 넘어간다. */
    @Bean
    public DefaultErrorHandler orderErrorHandler() {
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(6);
        backOff.setInitialInterval(1000);
        backOff.setMultiplier(2);
        backOff.setMaxInterval(10000);
        DefaultErrorHandler handler = new DefaultErrorHandler(
                // 파티션을 정하지 않아야(-1) DLT의 파티션 수가 원래 토픽과 달라도 보낼 수 있다
                new DeadLetterPublishingRecoverer(deadLetterTemplate(), (record, e) -> new TopicPartition(DEAD_LETTER_TOPIC, -1)),
                backOff);
        handler.addNotRetryableExceptions(UnknownReservationException.class);
        return handler;
    }

    /** 읽지 못한 메시지는 원래 바이트 그대로, 처리하지 못한 메시지는 JSON으로 보관한다. */
    private KafkaTemplate<String, Object> deadLetterTemplate() {
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers),
                new StringSerializer(),
                new DelegatingByTypeSerializer(Map.of(
                        byte[].class, new ByteArraySerializer(), OrderCreatedEvent.class, new JsonSerializer<>()))));
    }
}
