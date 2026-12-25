package com.ecommerce.order.service;

import com.ecommerce.order.exception.OrderRejectedException;
import com.ecommerce.order.exception.ServiceException;
import com.ecommerce.order.exception.ServiceExceptionCode;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

/** 상품 서비스에 재고 예약을 요청한다. */
@Slf4j
@Component
public class StockClient {

    private final RestTemplate rest;

    public StockClient(RestTemplateBuilder builder, @Value("${product-api.url}") String url) {
        // 기본 커넥션 풀은 서버당 5개뿐이라 동시 주문이 여기서 줄을 선다
        CloseableHttpClient http = HttpClients.custom().setMaxConnPerRoute(200).setMaxConnTotal(200).build();
        this.rest = builder.rootUri(url)
                .requestFactory(() -> new HttpComponentsClientHttpRequestFactory(http))
                .setConnectTimeout(Duration.ofSeconds(1))
                .setReadTimeout(Duration.ofSeconds(5))
                .errorHandler(new RejectionAwareErrorHandler())
                .build();
    }

    public Reservation reserve(Long productId, String userId, int quantity) {
        ResponseEntity<Reservation> response;
        try {
            response = rest.postForEntity("/internal/products/{id}/reservations",
                    Map.of("userId", userId, "quantity", quantity), Reservation.class, productId);
        } catch (RestClientException e) {
            log.error("재고 예약 요청 실패: {}", e.getMessage());
            throw new ServiceException(ServiceExceptionCode.STOCK_UNAVAILABLE);
        }
        Reservation reservation = response.getBody();
        if (reservation == null || reservation.getCode() == null) {
            throw new ServiceException(ServiceExceptionCode.STOCK_UNAVAILABLE);
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new OrderRejectedException(reservation.getCode());
        }
        return reservation;
    }

    public void release(Long reservationId) {
        rest.delete("/internal/reservations/{id}", reservationId);
    }

    /** 품절·중복(409)과 없는 상품(404)은 장애가 아니라 정해진 응답이므로 본문을 읽는다. */
    private static class RejectionAwareErrorHandler extends DefaultResponseErrorHandler {
        @Override
        public boolean hasError(ClientHttpResponse response) throws IOException {
            int status = response.getRawStatusCode();
            return status != 409 && status != 404 && super.hasError(response);
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Reservation {
        private String code;
        private Long reservationId;
        private BigDecimal unitPrice;
    }
}
