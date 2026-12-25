package com.ecommerce.product.reservation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@Component
public class OrderClient {

    private final RestTemplate rest;

    public OrderClient(RestTemplateBuilder builder, @Value("${order-api.url}") String url) {
        this.rest = builder.rootUri(url)
                .setConnectTimeout(Duration.ofSeconds(1)).setReadTimeout(Duration.ofSeconds(5)).build();
    }

    /** 주문이 있으면 주문 번호를 돌려준다. 비어 있으면 이 예약으로는 앞으로도 주문이 생기지 않는다. */
    public Optional<Long> settle(Long reservationId) {
        Map<?, ?> body = rest.postForObject("/internal/reservations/{id}/settle", null, Map.class, reservationId);
        if (body == null || !body.containsKey("orderId")) {
            throw new IllegalStateException("주문 서비스의 응답을 알 수 없습니다.");
        }
        return Optional.ofNullable((Number) body.get("orderId")).map(Number::longValue);
    }
}
